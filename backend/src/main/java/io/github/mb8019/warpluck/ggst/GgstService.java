package io.github.mb8019.warpluck.ggst;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ExecutionException;
import java.util.function.Supplier;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import io.github.mb8019.warpluck.config.UserFacingException;
import tools.jackson.databind.JsonNode;

/**
 * 길티기어 -Strive- 닉네임 검색과 전적. puddle.farm에서 받은 캐릭터별 레이팅, 최근 몇 주 상성, 최근 경기를 한 화면 분량으로 묶는다.
 * 같은 검색어·플레이어는 cacheFor 동안 다시 받지 않는다 (일부 캐릭터를 받지 못한 결과는 담아 두지 않는다).
 * 같은 검색어·플레이어를 여러 명이 동시에 열면 puddle.farm에는 한 번만 묻고 그 결과를 같이 쓴다.
 */
@Component
public class GgstService {

    static final String DISABLED = "지금은 길티기어 전적을 볼 수 없어요.";
    static final String NOT_FOUND = "그 플레이어를 찾지 못했어요.";
    /** 검색 결과에 보여 줄 플레이어 수 */
    static final int MAX_PLAYERS = 20;
    /** 플레이어 하나에 보여 줄 대회 표시 수 */
    private static final int MAX_TAGS = 6;
    /** 이름·캐릭터 같은 글자 값의 최대 길이 */
    private static final int MAX_TEXT = 60;
    /** 캐릭터 상세를 동시에 받는 수 */
    private static final int READERS = 4;
    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT);

    private final PuddleFarmClient client;
    private final GgstProperties properties;
    private final Clock clock;
    private final Cache<String, GgstSearch> searches;
    private final Cache<String, GgstProfile> profiles;
    /** 지금 받는 중인 검색·플레이어 (같은 요청이 오면 이 결과를 같이 기다린다) */
    private final Map<String, CompletableFuture<Object>> loading = new ConcurrentHashMap<>();

    @Autowired
    public GgstService(PuddleFarmClient client, GgstProperties properties) {
        this(client, properties, Clock.systemUTC());
    }

    GgstService(PuddleFarmClient client, GgstProperties properties, Clock clock) {
        this.client = client;
        this.properties = properties;
        this.clock = clock;
        this.searches = Caffeine.newBuilder().expireAfterWrite(properties.cacheFor()).maximumSize(1_000).build();
        this.profiles = Caffeine.newBuilder().expireAfterWrite(properties.cacheFor()).maximumSize(1_000).build();
    }

    /** 닉네임(일부)으로 찾는다. query는 컨트롤러가 다듬어 둔 값 */
    public GgstSearch search(String query) {
        requireEnabled();
        String key = query.toLowerCase(Locale.ROOT);
        GgstSearch cached = searches.getIfPresent(key);
        if (cached != null) {
            return cached;
        }
        return once("search:" + key, () -> {
            GgstSearch result = load(query);
            searches.put(key, result);
            return result;
        });
    }

    private GgstSearch load(String query) {
        JsonNode body = client.search(query);
        // 플레이어 → 캐릭터 코드 → 캐릭터. 같은 줄이 두 번 오면 레이팅 높은 쪽 하나만 둔다
        Map<String, Map<String, GgstSearch.Character>> characters = new LinkedHashMap<>();
        Map<String, String> names = new LinkedHashMap<>();
        if (body != null) {
            for (JsonNode row : body.path("results")) {
                String id = id(row.path("id"));
                String code = code(row.path("char_short"));
                if (id == null || code == null) {
                    continue;
                }
                names.putIfAbsent(id, text(row.path("name")));
                characters.computeIfAbsent(id, ignored -> new LinkedHashMap<>())
                        .merge(code, new GgstSearch.Character(code, text(row.path("char_long")), GgstRank.of(row.path("rating").asLong(0))),
                                (a, b) -> sortKey(a) <= sortKey(b) ? a : b);
            }
        }
        List<GgstSearch.Player> players = new ArrayList<>();
        characters.forEach((id, byCode) -> {
            List<GgstSearch.Character> sorted = byCode.values().stream().sorted(Comparator.comparing(GgstService::sortKey)).toList();
            players.add(new GgstSearch.Player(id, names.get(id), sorted));
        });
        // 이름이 검색어와 똑같은 플레이어 먼저, 그다음 가장 높은 캐릭터 레이팅 순
        players.sort(Comparator.<GgstSearch.Player, Boolean>comparing(player -> !player.name().equalsIgnoreCase(query))
                .thenComparing(player -> sortKey(player.characters().getFirst())));
        return new GgstSearch(query, List.copyOf(players.subList(0, Math.min(players.size(), MAX_PLAYERS))));
    }

    /** 플레이어 한 명의 전적. id는 숫자만 (컨트롤러가 확인한다) */
    public GgstProfile profile(String id) {
        requireEnabled();
        GgstProfile cached = profiles.getIfPresent(id);
        if (cached != null) {
            return cached;
        }
        return once("player:" + id, () -> loadProfile(id));
    }

    private GgstProfile loadProfile(String id) {
        JsonNode player = client.player(id);
        if (player == null || id(player.path("id")) == null) {
            throw new UserFacingException(HttpStatus.NOT_FOUND, NOT_FOUND);
        }
        record Rated(String code, String name, long rating, boolean legend, Integer characterRank) {
        }
        // 같은 캐릭터가 두 번 오면 레이팅 높은 쪽 하나만 둔다 (화면에서 캐릭터 코드로 카드를 구분한다)
        Map<String, Rated> byCode = new LinkedHashMap<>();
        for (JsonNode row : player.path("ratings")) {
            String code = code(row.path("char_short"));
            if (code != null) {
                byCode.merge(code, new Rated(code, text(row.path("character")), row.path("rating").asLong(0),
                        row.path("is_legend").asBoolean(false), positive(row.path("top_char").asInt(0))),
                        (a, b) -> a.rating() >= b.rating() ? a : b);
            }
        }
        List<Rated> rated = new ArrayList<>(byCode.values());
        rated.sort(Comparator.comparingLong(Rated::rating).reversed());
        List<Rated> detailed = rated.subList(0, Math.min(rated.size(), properties.detailCharacters()));
        Map<String, Future<GgstProfile.Detail>> details = new LinkedHashMap<>();
        Semaphore slots = new Semaphore(READERS);
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (Rated character : detailed) {
                details.put(character.code(), executor.submit(() -> {
                    slots.acquireUninterruptibly();
                    try {
                        return detail(id, character.code());
                    } finally {
                        slots.release();
                    }
                }));
            }
        }
        List<GgstProfile.CharacterStats> characters = new ArrayList<>();
        int wins = 0;
        int games = 0;
        boolean complete = true;
        for (Rated character : rated) {
            GgstProfile.Detail detail = null;
            boolean failed = false;
            Future<GgstProfile.Detail> future = details.get(character.code());
            if (future != null) {
                try {
                    detail = future.get();
                    wins += detail.wins();
                    games += detail.games();
                } catch (ExecutionException e) {
                    failed = true;
                    complete = false;
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    failed = true;
                    complete = false;
                }
            }
            characters.add(new GgstProfile.CharacterStats(character.code(), character.name(), GgstRank.of(character.rating()),
                    character.legend(), character.characterRank(), detail, failed));
        }
        List<String> tags = new ArrayList<>();
        for (JsonNode tag : player.path("tags")) {
            String text = text(tag.path("tag"));
            if (!text.isEmpty() && tags.size() < MAX_TAGS) {
                tags.add(text);
            }
        }
        GgstProfile profile = new GgstProfile(id(player.path("id")), text(player.path("name")), optional(player.path("platform")),
                optional(player.path("status")), positive(player.path("top_global").asInt(0)), List.copyOf(tags),
                properties.matchupWeeks(), wins, games, List.copyOf(characters), clock.instant());
        if (complete) {
            profiles.put(id, profile);
        }
        return profile;
    }

    /** 한 캐릭터의 기간 승률·상성과 최근 경기. puddle.farm이 실패하면 예외 (그 캐릭터만 "받지 못함"으로 보여 준다) */
    private GgstProfile.Detail detail(String id, String code) {
        JsonNode matchups = client.matchups(id, code, properties.matchupWeeks());
        JsonNode history = client.history(id, code, properties.recentMatches());
        List<GgstProfile.Matchup> rows = new ArrayList<>();
        int wins = 0;
        int games = 0;
        if (matchups != null) {
            for (JsonNode row : matchups.path("matchups")) {
                String opponent = code(row.path("char_short"));
                int won = Math.max(0, row.path("wins").asInt(0));
                int total = Math.max(0, row.path("total_games").asInt(0));
                if (opponent == null || total == 0) {
                    continue;
                }
                won = Math.min(won, total);
                rows.add(new GgstProfile.Matchup(opponent, text(row.path("char_name")), won, total));
                wins += won;
                games += total;
            }
        }
        rows.sort(Comparator.comparingInt(GgstProfile.Matchup::games).reversed().thenComparing(GgstProfile.Matchup::code));
        List<GgstProfile.Match> recent = new ArrayList<>();
        if (history != null) {
            for (JsonNode row : history.path("history")) {
                if (recent.size() >= properties.recentMatches()) {
                    break;
                }
                recent.add(new GgstProfile.Match(timestamp(row.path("timestamp")), row.path("result_win").asBoolean(false),
                        id(row.path("opponent_id")), text(row.path("opponent_name")), optional(row.path("opponent_platform")),
                        code(row.path("opponent_character_short")), text(row.path("opponent_character")),
                        GgstRank.of(row.path("opponent_rating_value").asLong(0)), row.path("opponent_is_legend").asBoolean(false)));
            }
        }
        return new GgstProfile.Detail(wins, games, List.copyOf(rows), List.copyOf(recent));
    }

    /**
     * 같은 열쇠를 다른 요청이 지금 받고 있으면 그 결과(또는 오류)를 같이 쓴다. 아니면 직접 받는다.
     * 끝나면 열쇠를 지우므로, 그 뒤 요청은 캐시나 새로 받기로 간다
     */
    @SuppressWarnings("unchecked")
    private <T> T once(String key, Supplier<T> load) {
        CompletableFuture<Object> mine = new CompletableFuture<>();
        CompletableFuture<Object> running = loading.putIfAbsent(key, mine);
        if (running != null) {
            try {
                return (T) running.join();
            } catch (CompletionException e) {
                if (e.getCause() instanceof RuntimeException cause) {
                    throw cause;
                }
                throw e;
            }
        }
        try {
            T value = load.get();
            mine.complete(value);
            return value;
        } catch (RuntimeException e) {
            mine.completeExceptionally(e);
            throw e;
        } finally {
            loading.remove(key, mine);
        }
    }

    private void requireEnabled() {
        if (!properties.enabled()) {
            throw new UserFacingException(HttpStatus.SERVICE_UNAVAILABLE, DISABLED);
        }
    }

    /** 레이팅 높은 순으로 줄 세우는 값 */
    private static long sortKey(GgstSearch.Character character) {
        long rating = "DR".equals(character.rank().unit()) ? GgstRank.VANQUISHER_BASE + character.rank().points() : character.rank().points();
        return -rating;
    }

    /** 플레이어 번호: puddle.farm은 64비트 숫자를 글자로 준다 (자바스크립트에서 잘리지 않게 글자 그대로 넘긴다) */
    private static String id(JsonNode node) {
        String text = node.isNumber() ? node.asString() : node.isString() ? node.asString().strip() : "";
        return text.matches("\\d{1,20}") && !text.equals("0") ? text : null;
    }

    /** 두 글자 캐릭터 코드 (영문 대문자) */
    private static String code(JsonNode node) {
        String text = node.isString() ? node.asString().strip() : "";
        return text.matches("[A-Z]{2}") ? text : null;
    }

    private static String text(JsonNode node) {
        String text = node.isString() ? node.asString().strip() : "";
        return text.length() > MAX_TEXT ? text.substring(0, MAX_TEXT) : text;
    }

    private static String optional(JsonNode node) {
        String text = text(node);
        return text.isEmpty() ? null : text;
    }

    private static Integer positive(int value) {
        return value > 0 ? value : null;
    }

    /** "2026-10-26 15:15:55" (UTC). 모르면 null */
    private static Instant timestamp(JsonNode node) {
        try {
            return LocalDateTime.parse(text(node), TIMESTAMP).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
