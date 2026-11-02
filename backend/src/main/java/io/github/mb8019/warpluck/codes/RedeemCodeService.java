package io.github.mb8019.warpluck.codes;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import io.github.mb8019.warpluck.config.BackgroundRefresh;
import io.github.mb8019.warpluck.game.Game;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 게임별 리딤코드 목록. 공식 목록이 없어서 커뮤니티 목록을 쓴다.
 * <ul>
 *   <li>원신·스타레일·젠레스: 두 곳을 합친다. 둘 중 한 곳이라도 사용 가능이라고 하면 보여 준다 (새 코드가 한쪽에 먼저 올라오는 경우가 많다)
 *     <ul>
 *       <li>hoyo-codes: 실제 계정으로 입력해 보고 아직 쓸 수 있는 코드만 준다 (만료되면 빠진다)</li>
 *       <li>hoyoverse-api(ennead): 사용 가능·만료 코드를 나눠 주고 보상 목록이 있다</li>
 *     </ul>
 *   </li>
 *   <li>명조: 공개 API가 없어서 wuwa-today 목록(사람이 두 곳 이상에서 확인한 코드만 올리고 만료일을 적는다)을 쓴다</li>
 * </ul>
 * 목록은 refresh 간격마다 다시 받고, 받지 못하면 예전에 받은 목록을 그대로 보여 준다.
 * 화면(codesForPage)은 받아 둔 목록을 바로 주고 오래됐으면 뒤에서 다시 받는다 (바깥 사이트를 기다리지 않는다).
 * 디스코드 알림(codes)은 오래됐으면 새 목록을 받을 때까지 기다린다.
 * 만료일을 아는 코드는 그 시각이 지나면 다시 받기 전이라도 뺀다.
 */
@Component
public class RedeemCodeService {

    private static final Logger log = LoggerFactory.getLogger(RedeemCodeService.class);
    /** 코드는 영문 대문자와 숫자다. 교환 주소에 그대로 넣으니 그 밖의 값은 버린다 */
    private static final Pattern CODE = Pattern.compile("[A-Z0-9]{5,32}");
    /** 보상 나누기: 쉼표·세미콜론·줄바꿈. 천 단위 쉼표(15,000)에서는 나누지 않는다 */
    private static final Pattern REWARD_SEPARATOR = Pattern.compile(",(?!\\d{3}(?!\\d))|;|\\n");
    /** 호요버스 게임에서 자주 나오는 보상 이름만 한국어로 바꾼다 (나머지는 받은 그대로) */
    private static final Map<Pattern, String> HOYO_REWARD_NAMES = Map.of(
            Pattern.compile("(?i)\\bprimogems?\\b"), "원석",
            Pattern.compile("(?i)\\bmora\\b"), "모라",
            Pattern.compile("(?i)\\bhero'?s wit\\b"), "영웅의 경험",
            Pattern.compile("(?i)\\bstellar jades?\\b"), "성옥",
            Pattern.compile("(?i)\\bcredits?\\b"), "크레딧",
            Pattern.compile("(?i)\\bpolychromes?\\b"), "필름",
            Pattern.compile("(?i)\\bdenn(?:y|ies)\\b"), "디니");
    /** 명조 보상 이름 (게임의 한국어 이름표 기준). 등급이 붙는 아이템은 아래 WUWA_TIERED에서 따로 바꾼다 */
    private static final Map<Pattern, String> WUWA_REWARD_NAMES = Map.of(
            Pattern.compile("(?i)\\bastrites?\\b"), "별의 소리",
            Pattern.compile("(?i)\\bshell credits?\\b"), "클램 코인",
            Pattern.compile("(?i)\\blunites?\\b"), "달빛",
            Pattern.compile("(?i)\\bunion exp\\b"), "연각 경험치",
            Pattern.compile("(?i)\\blustrous tides?\\b"), "회오리의 무늬",
            Pattern.compile("(?i)\\bradiant tides?\\b"), "금빛 파도의 무늬",
            Pattern.compile("(?i)\\bforging tides?\\b"), "울린 조수의 무늬",
            Pattern.compile("(?i)\\bcrystal solvents?\\b"), "결정 용제",
            Pattern.compile("(?i)\\bpremium tuners?\\b"), "특급 튜너");
    private static final Pattern WUWA_TIERED = Pattern.compile(
            "(?i)\\b(basic|medium|advanced|premium)\\s+(resonance potion|revival inhaler|energy bag|energy core|sealed tube)s?\\b");
    private static final Map<String, String> WUWA_TIERS = Map.of("basic", "초급", "medium", "중급", "advanced", "고급", "premium", "특급");
    private static final Map<String, String> WUWA_TIERED_ITEMS = Map.of(
            "resonance potion", "공명 촉진제",
            "revival inhaler", "흡입식 소생제",
            "energy bag", "에너지 주머니",
            "energy core", "에너지 코어",
            "sealed tube", "비밀음파 통");

    private final RestClient restClient;
    private final RedeemCodeProperties properties;
    private final Clock clock;
    private final Executor background;
    private final Map<Game, Entry> entries = new ConcurrentHashMap<>();

    @Autowired
    public RedeemCodeService(RestClient codesRestClient, RedeemCodeProperties properties) {
        this(codesRestClient, properties, Clock.systemUTC());
    }

    RedeemCodeService(RestClient restClient, RedeemCodeProperties properties, Clock clock) {
        this(restClient, properties, clock, null);
    }

    /** background: 뒤에서 다시 받을 때 쓰는 실행기 (null이면 가상 스레드) */
    RedeemCodeService(RestClient restClient, RedeemCodeProperties properties, Clock clock, Executor background) {
        this.restClient = restClient;
        this.properties = properties;
        this.clock = clock;
        this.background = background;
    }

    /**
     * 게임마다 받아 둔 목록. 한 게임은 한 번에 한 요청만 갱신한다 (가상 스레드라 synchronized 대신 락).
     * 화면은 락 없이 읽는다 (갱신하는 동안 기다리지 않게)
     */
    private final class Entry {
        final ReentrantLock lock = new ReentrantLock();
        final BackgroundRefresh refresher = background == null ? new BackgroundRefresh() : new BackgroundRefresh(background);
        volatile List<RedeemCodes.Code> codes = List.of();
        volatile Instant checkedAt;
        volatile Instant failedAt;
    }

    /** 서버가 켜지면 뒤에서 미리 받아 둔다 (켜진 뒤 첫 방문자가 바깥 사이트를 기다리지 않게) */
    @EventListener(ApplicationReadyEvent.class)
    void warmUp() {
        if (!properties.enabled()) {
            return;
        }
        for (Game game : Game.values()) {
            entries.computeIfAbsent(game, key -> new Entry()).refresher.start(() -> codes(game));
        }
    }

    /** 다시 받을 때가 됐는지 (받지 못한 뒤에는 retryAfter 동안 기다린다) */
    private boolean due(Entry entry, Instant now) {
        boolean fresh = entry.checkedAt != null && now.isBefore(entry.checkedAt.plus(properties.refresh()));
        boolean waiting = entry.failedAt != null && now.isBefore(entry.failedAt.plus(properties.retryAfter()));
        return properties.enabled() && !fresh && !waiting;
    }

    /** 오래됐으면 새 목록을 받을 때까지 기다린다 (디스코드 알림이 쓴다) */
    public RedeemCodes codes(Game game) {
        Entry entry = entries.computeIfAbsent(game, key -> new Entry());
        entry.lock.lock();
        try {
            Instant now = clock.instant();
            if (due(entry, now)) {
                refresh(game, entry, now);
            }
            return snapshot(game, entry, now);
        } finally {
            entry.lock.unlock();
        }
    }

    /**
     * 화면용: 받아 둔 목록을 바로 주고, 오래됐으면 뒤에서 다시 받는다. 아직 한 번도 받아 보지 않았으면 받을 때까지 기다린다
     */
    public RedeemCodes codesForPage(Game game) {
        Entry entry = entries.computeIfAbsent(game, key -> new Entry());
        if (entry.checkedAt == null && entry.failedAt == null) {
            return codes(game);
        }
        Instant now = clock.instant();
        if (due(entry, now)) {
            entry.refresher.start(() -> codes(game));
        }
        return snapshot(game, entry, clock.instant());
    }

    private RedeemCodes snapshot(Game game, Entry entry, Instant now) {
        Instant checkedAt = entry.checkedAt;
        boolean stale = checkedAt != null && entry.failedAt != null;
        // 만료일이 지난 코드는 목록을 다시 받기 전이라도 뺀다 (예전 목록을 보여 줄 때도)
        List<RedeemCodes.Code> live = entry.codes.stream()
                .filter(code -> code.expiresAt() == null || now.isBefore(code.expiresAt()))
                .toList();
        return new RedeemCodes(game.slug(), true, live, checkedAt, stale);
    }

    private void refresh(Game game, Entry entry, Instant now) {
        Optional<List<RedeemCodes.Code>> fetched = game.provider() == Game.Provider.KURO ? fetchWuwa(game) : fetchHoyoverse(game);
        if (fetched.isEmpty()) {
            entry.failedAt = now;
            return;
        }
        entry.codes = fetched.get();
        entry.failedAt = null;
        entry.checkedAt = now;
        log.info("redeem codes for {}: {}", game.slug(), entry.codes.size());
    }

    /** 두 곳 모두 받지 못했을 때만 빈 값 (한 곳이면 그 목록으로 충분하다) */
    private Optional<List<RedeemCodes.Code>> fetchHoyoverse(Game game) {
        Optional<List<Found>> verified = fetchHoyoCodes(game);
        Optional<List<Found>> listed = fetchEnnead(game);
        if (verified.isEmpty() && listed.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(merge(game, verified.orElse(List.of()), listed.orElse(List.of())));
    }

    /** 코드 하나와 보상 (출처마다 모양이 달라서 문자열 목록으로 맞춘다) */
    record Found(String code, List<String> rewards) {
    }

    /** 새로 들어온 코드가 위로 오게: hoyo-codes(새것 먼저로 정렬) 다음에 ennead에만 있는 코드. 보상은 목록으로 주는 ennead를 먼저 쓴다 */
    static List<RedeemCodes.Code> merge(Game game, List<Found> verified, List<Found> listed) {
        Map<String, List<String>> rewardsByCode = new LinkedHashMap<>();
        for (Found found : listed) {
            rewardsByCode.put(found.code(), found.rewards());
        }
        Map<String, List<String>> merged = new LinkedHashMap<>();
        for (Found found : verified) {
            List<String> rewards = rewardsByCode.getOrDefault(found.code(), List.of());
            merged.putIfAbsent(found.code(), rewards.isEmpty() ? found.rewards() : rewards);
        }
        for (Found found : listed) {
            merged.putIfAbsent(found.code(), found.rewards());
        }
        List<RedeemCodes.Code> codes = new ArrayList<>();
        merged.forEach((code, rewards) -> codes.add(new RedeemCodes.Code(code, rewards.stream().map(reward -> korean(game, reward)).toList(),
                redeemUrl(game, code), null)));
        return List.copyOf(codes);
    }

    /** 공식 교환 페이지. 호요버스 계정으로 로그인하면 코드가 채워진 채로 교환할 수 있다. 명조는 게임 안에서만 교환해서 없다 */
    static String redeemUrl(Game game, String code) {
        return switch (game) {
            case GENSHIN -> "https://genshin.hoyoverse.com/en/gift?code=" + code;
            case STAR_RAIL -> "https://hsr.hoyoverse.com/gift?code=" + code;
            case ZZZ -> "https://zenless.hoyoverse.com/redemption?code=" + code;
            case WUTHERING_WAVES -> null;
        };
    }

    static String korean(Game game, String reward) {
        if (game.provider() == Game.Provider.KURO) {
            String out = WUWA_TIERED.matcher(reward).replaceAll(match -> Matcher.quoteReplacement(
                    WUWA_TIERS.get(match.group(1).toLowerCase(Locale.ROOT)) + " "
                            + WUWA_TIERED_ITEMS.get(match.group(2).toLowerCase(Locale.ROOT))));
            return replaceAll(out, WUWA_REWARD_NAMES);
        }
        return replaceAll(reward, HOYO_REWARD_NAMES);
    }

    private static String replaceAll(String text, Map<Pattern, String> names) {
        String out = text;
        for (Map.Entry<Pattern, String> name : names.entrySet()) {
            out = name.getKey().matcher(out).replaceAll(name.getValue());
        }
        return out;
    }

    /** hoyo-codes: {"codes":[{"id":3,"code":"…","status":"OK","rewards":"Primogems x60, Mora x5000"}]} — id가 클수록 새 코드 */
    private Optional<List<Found>> fetchHoyoCodes(Game game) {
        String key = switch (game) {
            case GENSHIN -> "genshin";
            case STAR_RAIL -> "hkrpg";
            default -> "nap";
        };
        JsonNode body = get(properties.hoyoCodesUrl() + "/codes?game=" + key, "hoyo-codes", game);
        if (body == null || !body.path("codes").isArray()) {
            return Optional.empty();
        }
        List<JsonNode> items = new ArrayList<>();
        body.path("codes").forEach(items::add);
        items.sort((a, b) -> Long.compare(b.path("id").asLong(0), a.path("id").asLong(0)));
        List<Found> found = new ArrayList<>();
        for (JsonNode item : items) {
            if (!"OK".equals(item.path("status").asString("OK"))) {
                continue;
            }
            code(item.path("code").asString("")).ifPresent(code -> found.add(new Found(code, splitRewards(item.path("rewards").asString("")))));
        }
        return Optional.of(found);
    }

    /** hoyoverse-api: {"active":[{"code":"…","rewards":["Primogems x60"]}],"inactive":[…]} — 사용 가능한 것만 쓴다 */
    private Optional<List<Found>> fetchEnnead(Game game) {
        String key = switch (game) {
            case GENSHIN -> "genshin";
            case STAR_RAIL -> "starrail";
            default -> "zenless";
        };
        JsonNode body = get(properties.enneadUrl() + "/mihoyo/" + key + "/codes", "hoyoverse-api", game);
        if (body == null || !body.path("active").isArray()) {
            return Optional.empty();
        }
        List<Found> found = new ArrayList<>();
        for (JsonNode item : body.path("active")) {
            code(item.path("code").asString("")).ifPresent(code -> found.add(new Found(code, rewardList(item.path("rewards")))));
        }
        return Optional.of(found);
    }

    /**
     * wuwa-today: {"active":[{"code":"…","rewards":"50 Astrite, 15,000 Shell Credit","addedAt":"2026-10-01","expiresAt":"2026-10-13" | null}]}.
     * 새로 들어온 코드(addedAt이 늦은 것)가 위로 온다
     */
    private Optional<List<RedeemCodes.Code>> fetchWuwa(Game game) {
        JsonNode body = get(properties.wuwaCodesUrl(), "wuwa-today", game);
        if (body == null || !body.path("active").isArray()) {
            return Optional.empty();
        }
        List<JsonNode> items = new ArrayList<>();
        body.path("active").forEach(items::add);
        // 날짜 문자열(YYYY-MM-DD)은 글자 순서가 곧 날짜 순서다. 정렬은 안정적이라 같은 날이면 목록 순서를 지킨다
        items.sort(Comparator.comparing((JsonNode item) -> item.path("addedAt").asString("")).reversed());
        Map<String, RedeemCodes.Code> codes = new LinkedHashMap<>();
        for (JsonNode item : items) {
            code(item.path("code").asString("")).ifPresent(code -> codes.putIfAbsent(code, new RedeemCodes.Code(code,
                    rewardList(item.path("rewards")).stream().map(reward -> korean(game, reward)).toList(),
                    null, expiry(item.path("expiresAt").asString("")))));
        }
        return Optional.of(List.copyOf(codes.values()));
    }

    /**
     * 만료 시각. 시각까지 있으면 그대로, 날짜만 있으면 그날 끝(UTC)까지 쓸 수 있다고 본다.
     * 비어 있거나 모르는 모양이면 기한 없음 (목록에서 빠질 때까지 보여 준다)
     */
    static Instant expiry(String raw) {
        String text = raw.strip();
        if (text.isEmpty()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(text).toInstant();
        } catch (DateTimeParseException e) {
            // 날짜만 있는 경우
        }
        try {
            return LocalDate.parse(text).plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** 응답을 글자로 받아서 읽는다: raw.githubusercontent.com은 JSON 파일도 text/plain으로 준다 */
    private JsonNode get(String url, String source, Game game) {
        try {
            String body = restClient.get().uri(url).retrieve().body(String.class);
            return body == null ? null : JsonMapper.shared().readTree(body);
        } catch (RestClientException | JacksonException e) {
            log.info("{} codes unavailable for {}: {}", source, game.slug(), e.getClass().getSimpleName());
            return null;
        }
    }

    private static Optional<String> code(String raw) {
        String code = raw.strip().toUpperCase(Locale.ROOT);
        return CODE.matcher(code).matches() ? Optional.of(code) : Optional.empty();
    }

    /** 보상은 목록(["Primogems x60"])이나 한 문장("60 Primogems, 5 Hero's Wit")으로 온다 */
    private static List<String> rewardList(JsonNode rewards) {
        if (!rewards.isArray()) {
            return splitRewards(rewards.asString(""));
        }
        List<String> out = new ArrayList<>();
        rewards.forEach(reward -> {
            String text = reward.asString("").strip();
            if (!text.isEmpty()) {
                out.add(text);
            }
        });
        return List.copyOf(out);
    }

    private static List<String> splitRewards(String rewards) {
        return Arrays.stream(REWARD_SEPARATOR.split(rewards)).map(String::strip).filter(text -> !text.isEmpty()).toList();
    }
}
