package io.github.mb8019.warpluck.broadcast;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import io.github.mb8019.warpluck.eternalreturn.EternalReturnNotices;
import io.github.mb8019.warpluck.notify.BroadcastNotifier;
import io.github.mb8019.warpluck.notify.YoutubeFeed;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 게임별 특별방송 일정. refresh(기본 30분)마다 공지를 받아 두고, 화면은 받아 둔 것을 본다 (화면을 연다고 바깥에 묻지 않는다).
 * checkEvery(기본 1분)마다 받아 둔 일정으로 방송이 시작됐는지 보고 디스코드 알림(BroadcastNotifier)에 넘긴다.
 * <ul>
 * <li>원신·스타레일·젠레스: HoYoLAB 공식 소식. 고른 공지만 본문을 한 번 받아서 방송 주소를 찾는다
 * <li>블루 아카이브 한섭: 공식 커뮤니티의 방송 공지 (본문은 새 공지·고친 공지만 다시 읽는다)
 * <li>블루 아카이브 일섭: 공식 사이트 공지 중 페스·주년 방송만 (분기 방송·미니 방송은 뺀다)
 * <li>명조: 공식 유튜브 채널 RSS의 "Version X.X Preview Special Broadcast" 라이브. 시작 시각은 영상 페이지에서 읽어 기억한다
 * <li>모든 게임: 공식 유튜브에 예약된 방송 라이브로 보러 가는 곳을 그 영상으로 채우고, 공지가 아직 없는 방송을 더한다
 * </ul>
 * 한 곳을 받지 못하면 그곳은 예전 것을 그대로 두고 retryAfter 뒤에 다시 해 본다.
 */
@Component
public class BroadcastService implements SchedulingConfigurer {

    private static final Logger log = LoggerFactory.getLogger(BroadcastService.class);
    /** 특별방송 화면이 있는 게임 */
    public static final List<String> GAMES = List.of("genshin", "starrail", "zzz", "wuwa", "bluearchive", "eternalreturn", "maplestory", "silverpalace", "lostark");
    /** HoYoLAB 게임 번호 */
    private static final Map<String, Integer> GIDS = Map.of("genshin", 2, "starrail", 6, "zzz", 8);
    /** 이터널 리턴 스팀 앱 번호 (공지 주소에 쓴다) */
    private static final int ETERNAL_RETURN_APP = 1049590;
    /** 블루 아카이브 공지는 이 기간 안에 올라온 것만 읽는다 */
    private static final Duration FORUM_LOOKBACK = Duration.ofDays(90);
    /** 방송이 이만큼 안으로 다가오면 retryAfter 간격으로 다시 받는다 (연기 공지를 놓치지 않게) */
    private static final Duration SOON = Duration.ofHours(1);
    /** 게임마다 보여 주는 블루 아카이브 한섭 방송 수 */
    static final int KEEP_FORUM = 8;
    /** 받아 둔 것의 열쇠: 블루 아카이브는 한섭·일섭을 따로 받아 두고 화면에는 합쳐서 준다 */
    private static final String BA_KR = "bluearchive-kr";
    private static final String BA_JP = "bluearchive-jp";
    private static final String WUWA = "wuwa";
    /** 메이플스토리: 공지 게시판에는 방송 예고가 거의 없어서 공식 유튜브(Maple Now, 쇼케이스)만 본다 */
    private static final String MAPLE = "maplestory";
    /** 실버 팰리스: 공식 사이트 공지에는 방송 시각이 그림으로만 있어서 공식 유튜브(영어 채널, Special Preview)만 본다. 한국어 채널은 영상이 없다 */
    private static final String SILVER_PALACE = "silverpalace";
    /** 로스트아크: 공지에는 방송 예고가 거의 없고 공식 유튜브(On Air, 로아온, 쇼케이스)에 라이브로 올라온다 */
    private static final String LOST_ARK = "lostark";
    /** 공식 유튜브가 유일한 출처인 게임 */
    private static final Set<String> YOUTUBE_ONLY = Set.of(WUWA, MAPLE, SILVER_PALACE, LOST_ARK);
    private static final String ETERNAL_RETURN = EternalReturnBroadcasts.GAME;

    /**
     * 받아 둔 것. 통째로 바꿔 끼운다. 열쇠(출처)는 genshin, starrail, zzz, bluearchive-kr, bluearchive-jp
     *
     * @param checked     출처마다 마지막으로 받은 때
     * @param fullAt      모든 출처를 마지막으로 받아 본 때 (refresh 간격의 기준)
     * @param attemptedAt 마지막으로 받아 본 때 (일부만 받은 것 포함, retryAfter의 기준)
     * @param failed      최근에 받지 못한 출처 (retryAfter 뒤에 그 출처만 다시 받는다)
     */
    private record State(Map<String, List<Broadcast>> byGame, Map<String, Instant> checked, Instant fullAt, Instant attemptedAt,
            Set<String> failed) {
    }

    /** 넥슨 포럼 목록의 공지 한 줄 */
    private record Listed(String threadId, String boardId, String title, Instant postedAt, long modified) {
    }

    private final RestClient restClient;
    private final BroadcastProperties properties;
    private final BroadcastNotifier notifier;
    private final YoutubeFeed youtube;
    private final Clock clock;
    /** 유튜브 방송 영상 페이지에서 읽은 시작 시각 (null = 아직 읽지 못함)과 다음에 다시 확인할 때 */
    private record WatchCheck(Instant start, Instant nextCheck) {
    }

    /** 영상 번호 → 시작 시각 */
    private final Map<String, WatchCheck> videoStarts = new ConcurrentHashMap<>();
    /** 출처 → 마지막으로 받은 채널 영상 목록 (RSS가 잠깐 안 될 때 이것으로 맞춘다) */
    private final Map<String, List<YoutubeFeed.Video>> lastVideos = new ConcurrentHashMap<>();
    /**
     * 방송으로 고른 영상 (채널별, 영상 번호 → 영상·마지막으로 목록에 보인 때). 채널이 영상을 많이 올리면 방송 영상이 RSS(최근 15편)에서
     * 밀려나는데, 그래도 BROADCAST_MEMORY 동안은 목록에 남긴다 (명조는 공지가 없어서 밀려나면 지난 방송이 사라졌다)
     */
    private record Seen(YoutubeFeed.Video video, Instant at) {
    }

    private final Map<String, Map<String, Seen>> broadcastVideos = new ConcurrentHashMap<>();
    static final Duration BROADCAST_MEMORY = Duration.ofDays(60);
    private static final int BROADCAST_MEMORY_SIZE = 10;
    /** 고른 방송 영상을 적어 두는 DB (null이면 메모리에만: 테스트). 서버를 다시 켜도 지난 방송을 잊지 않는다 */
    private final BroadcastVideos store;
    /** DB에 적어 둔 것을 한 번 되살렸는지 */
    private volatile boolean restored;
    /** 영상 번호 → DB에 마지막으로 본 때를 적은 때 (받을 때마다 쓰지 않게) */
    private final Map<String, Instant> savedAt = new ConcurrentHashMap<>();
    private static final Duration SAVE_EVERY = Duration.ofHours(6);
    /**
     * 명조는 공지가 없어서 RSS에서 밀려난 방송을 찾을 곳이 없다. 아는 방송이 이보다 적으면 채널의 라이브 탭에서 지난 방송을 찾아 채운다
     * (화면이 접어 보여 주는 지난 방송 수와 같다). 라이브 탭은 PAST_EVERY에 한 번만 연다
     */
    /** 라이브 탭에서 채우는 지난 방송 수: 보여 주는 수와 같게 (적으면 남는 자리에 기억해 둔 옛 방송이 들어가 버전이 건너뛰어 보였다) */
    static final int PAST_WANTED = HoyolabNews.KEEP;
    static final Duration PAST_EVERY = Duration.ofDays(1);
    private final Map<String, Instant> pastAt = new ConcurrentHashMap<>();
    /** 출처 → 채널 라이브 탭 페이지를 마지막으로 연 때 (RSS가 안 될 때만, 한 시간에 한 번) */
    private final Map<String, Instant> streamsAt = new ConcurrentHashMap<>();
    private static final Duration STREAMS_EVERY = Duration.ofHours(1);
    /** 유튜브가 확인 페이지로 돌려보내면 이만큼 유튜브 페이지(영상·라이브 탭)를 열지 않는다. RSS는 계속 본다 */
    private static final Duration YOUTUBE_PAUSE = Duration.ofHours(6);
    private volatile Instant youtubePausedUntil;
    /** 시작 시각을 읽지 못했으면 이만큼 뒤에 다시, 예약된 방송은 이만큼마다 다시 확인한다 (유튜브에 자주 묻지 않게) */
    private static final Duration WATCH_RETRY = Duration.ofHours(1);
    private static final Duration WATCH_RECHECK = Duration.ofHours(6);
    private static final Duration WATCH_LAST_LOOK = Duration.ofMinutes(30);
    /** 한 번 받을 때 영상 페이지를 여는 최대 수 (모든 게임을 합쳐서) */
    static final int WATCH_PER_REFRESH = 3;
    /** 영상 페이지는 이만큼만 읽는다 (시작 시각은 앞쪽에 있다) */
    private static final int WATCH_PAGE_MAX = 4 * 1024 * 1024;
    /** 공지 없이 유튜브에만 있는 방송은 시작 시각을 모르면 예약한 지 이만큼 안에만 보여 준다 */
    private static final Duration UNKNOWN_SHOWN = Duration.ofDays(21);
    /** 블루 아카이브 유튜브 방송과 공지는 시작 시각이 이만큼 안이면 같은 방송으로 본다 */
    private static final Duration SAME_BROADCAST = Duration.ofHours(3);
    private volatile State state = new State(Map.of(), Map.of(), null, null, Set.of());
    /** HoYoLAB 공지 번호 → 본문에서 찾은 방송 주소 ("" = 찾지 못함) */
    private final Map<String, String> watchUrls = new ConcurrentHashMap<>();
    /** 넥슨 포럼 "공지 번호:고친 시각" → 읽은 방송 */
    private final Map<String, List<Broadcast>> threads = new ConcurrentHashMap<>();

    @Autowired
    public BroadcastService(RestClient broadcastRestClient, BroadcastProperties properties, BroadcastNotifier notifier, YoutubeFeed youtube,
            BroadcastVideos store) {
        this(broadcastRestClient, properties, notifier, youtube, store, Clock.systemUTC());
    }

    BroadcastService(RestClient restClient, BroadcastProperties properties, BroadcastNotifier notifier, Clock clock) {
        this(restClient, properties, notifier, null, clock);
    }

    BroadcastService(RestClient restClient, BroadcastProperties properties, BroadcastNotifier notifier, YoutubeFeed youtube, Clock clock) {
        this(restClient, properties, notifier, youtube, null, clock);
    }

    BroadcastService(RestClient restClient, BroadcastProperties properties, BroadcastNotifier notifier, YoutubeFeed youtube, BroadcastVideos store,
            Clock clock) {
        this.restClient = restClient;
        this.properties = properties;
        this.notifier = notifier;
        this.youtube = youtube;
        this.store = store;
        this.clock = clock;
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        if (properties.enabled()) {
            registrar.addFixedDelayTask(new FixedDelayTask(this::scheduled, properties.checkEvery(), Duration.ofSeconds(10)));
        }
    }

    void scheduled() {
        try {
            tick();
        } catch (RuntimeException e) {
            log.warn("broadcast check failed: {}", e.getClass().getSimpleName());
        }
    }

    /** 받을 때가 됐으면 받고, 막 시작한 방송을 알림에 넘긴다 */
    void tick() {
        if (!properties.enabled()) {
            return;
        }
        Instant now = clock.instant();
        Set<String> due = dueSources(state, now);
        if (!due.isEmpty()) {
            refresh(now, due);
        }
        if (properties.alerts()) {
            notifier.announce(all(), properties.alertWindow());
        }
    }

    /** 받는 출처 (명조는 유튜브 채널, 일섭은 주소가 있을 때만. 영상 페이지를 열 몫을 공지가 없는 명조가 먼저 쓰게 맨 앞에 둔다) */
    private List<String> sources() {
        List<String> out = new ArrayList<>();
        if (channel(WUWA) != null) {
            out.add(WUWA);
        }
        out.addAll(List.of("genshin", "starrail", "zzz", BA_KR));
        if (base(properties.yostarUrl()) != null) {
            out.add(BA_JP);
        }
        if (eternalReturnUrl() != null || channel(ETERNAL_RETURN) != null) {
            out.add(ETERNAL_RETURN);
        }
        if (channel(MAPLE) != null) {
            out.add(MAPLE);
        }
        if (channel(SILVER_PALACE) != null) {
            out.add(SILVER_PALACE);
        }
        if (channel(LOST_ARK) != null) {
            out.add(LOST_ARK);
        }
        return out;
    }

    /**
     * 지금 받을 출처. refresh 간격마다 모두 받고, 그 사이에는 retryAfter마다 받지 못한 출처와
     * 방송이 한 시간 안으로 다가온 출처만 받는다 (연기 공지를 놓치지 않게. 다른 게임까지 자주 받지 않는다)
     */
    private Set<String> dueSources(State current, Instant now) {
        if (current.fullAt() == null || !now.isBefore(current.fullAt().plus(properties.refresh()))) {
            // 처음, 또는 refresh 간격이 지났다. 아무것도 받지 못했으면 retryAfter 뒤에 다시
            boolean nothingYet = current.checked().isEmpty() && current.attemptedAt() != null;
            if (nothingYet && now.isBefore(current.attemptedAt().plus(properties.retryAfter()))) {
                return Set.of();
            }
            return new LinkedHashSet<>(sources());
        }
        if (now.isBefore(current.attemptedAt().plus(properties.retryAfter()))) {
            return Set.of();
        }
        Set<String> due = new LinkedHashSet<>(current.failed());
        current.byGame().forEach((source, broadcasts) -> {
            if (broadcasts.stream().anyMatch(b -> b.startsAt() != null && b.startsAt().isAfter(now) && !b.startsAt().isAfter(now.plus(SOON)))) {
                due.add(source);
            }
        });
        due.retainAll(sources());
        return due;
    }

    /** 고른 출처를 받는다. 받지 못한 출처는 예전 것을 그대로 둔다 */
    void refresh(Instant now, Set<String> which) {
        restore(now);
        State current = state;
        Map<String, List<Broadcast>> next = new HashMap<>(current.byGame());
        Map<String, Instant> checked = new HashMap<>(current.checked());
        Set<String> failed = new HashSet<>(current.failed());
        int[] watchBudget = {WATCH_PER_REFRESH};
        for (String source : which) {
            Optional<List<Broadcast>> got = switch (source) {
                case BA_KR -> forum(now);
                case BA_JP -> yostar();
                // 명조는 공식 공지에 일정이 없어서 유튜브만 본다
                case WUWA, MAPLE, SILVER_PALACE, LOST_ARK -> Optional.of(List.<Broadcast>of());
                case ETERNAL_RETURN -> eternalReturn();
                default -> GIDS.containsKey(source) ? hoyolab(source) : Optional.empty();
            };
            if (got.isPresent() && channel(source) != null) {
                got = withYoutube(source, got.get(), now, watchBudget);
            }
            if (got.isPresent()) {
                next.put(source, got.get());
                checked.put(source, now);
                failed.remove(source);
            } else {
                failed.add(source);
            }
        }
        boolean full = which.containsAll(sources());
        state = new State(Map.copyOf(next), Map.copyOf(checked), full ? now : current.fullAt(), now, Set.copyOf(failed));
        if (!failed.isEmpty()) {
            log.info("broadcasts: {} unavailable, keeping what was fetched before", String.join(", ", failed.stream().sorted().toList()));
        }
    }

    /** 이 게임의 출처 (블루 아카이브는 한섭·일섭) */
    private List<String> sourcesOf(String game) {
        return "bluearchive".equals(game) ? List.of(BA_KR, BA_JP) : List.of(game);
    }

    /** 한 게임의 특별방송 (받아 둔 것). 확인 시각은 그 게임 출처를 마지막으로 받은 때 */
    public BroadcastList list(String game) {
        State current = state;
        List<String> mine = sourcesOf(game);
        List<Broadcast> broadcasts = mine.stream().flatMap(source -> current.byGame().getOrDefault(source, List.of()).stream()).toList();
        Instant checkedAt = mine.stream().map(current.checked()::get).filter(Objects::nonNull).min(Comparator.naturalOrder()).orElse(null);
        // 명조 채널을 꺼 두면 다른 출처를 마지막으로 받은 때를 쓴다 (빈 목록이 "받는 중"으로 보이지 않게)
        if (checkedAt == null && YOUTUBE_ONLY.contains(game) && channel(game) == null) {
            checkedAt = current.checked().values().stream().max(Comparator.naturalOrder()).orElse(null);
        }
        boolean stale = mine.stream().anyMatch(current.failed()::contains) || (checkedAt == null && current.attemptedAt() != null);
        return new BroadcastList(game, broadcasts, checkedAt, stale);
    }

    /** 받아 둔 모든 방송 */
    List<Broadcast> all() {
        return state.byGame().values().stream().flatMap(List::stream).toList();
    }

    // ---- HoYoLAB

    private Optional<List<Broadcast>> hoyolab(String game) {
        String base = base(properties.hoyolabUrl());
        if (base == null) {
            return Optional.empty();
        }
        List<HoyolabNews.Post> posts = new ArrayList<>();
        String lastId = null;
        for (int page = 0; page < properties.hoyolabPages(); page++) {
            UriComponentsBuilder uri = UriComponentsBuilder.fromUriString(base + "/community/post/wapi/getNewsList")
                    .queryParam("gids", GIDS.get(game))
                    .queryParam("page_size", 50)
                    .queryParam("type", 3);
            if (lastId != null) {
                uri.queryParam("last_id", lastId);
            }
            JsonNode body = get(uri.build().toUri(), true);
            List<HoyolabNews.Post> got = HoyolabNews.posts(body);
            if (got == null) {
                // 첫 쪽을 못 받으면 실패, 다음 쪽을 못 받으면 받은 데까지 쓴다
                if (page == 0) {
                    return Optional.empty();
                }
                break;
            }
            posts.addAll(got);
            lastId = HoyolabNews.nextPage(body);
            if (lastId == null) {
                break;
            }
        }
        List<Broadcast> out = new ArrayList<>();
        for (Broadcast broadcast : HoyolabNews.broadcasts(game, posts)) {
            String postId = broadcast.noticeUrl().substring(broadcast.noticeUrl().lastIndexOf('/') + 1);
            String watch = watchUrl(base, postId);
            out.add(new Broadcast(broadcast.id(), broadcast.game(), broadcast.region(), broadcast.title(), broadcast.startsAt(),
                    watch != null ? watch : Links.CHANNELS.get(game), broadcast.noticeUrl(), broadcast.postedAt()));
        }
        return Optional.of(List.copyOf(out));
    }

    /** 공지 본문의 방송 주소 (공지마다 한 번만 받는다. 받지 못하면 다음에 다시) */
    private String watchUrl(String base, String postId) {
        String known = watchUrls.get(postId);
        if (known != null) {
            return known.isEmpty() ? null : known;
        }
        URI uri = UriComponentsBuilder.fromUriString(base + "/community/post/wapi/getPostFull").queryParam("post_id", postId).build().toUri();
        JsonNode full = get(uri, true);
        if (!HoyolabNews.isPost(full)) {
            return null;
        }
        String url = HoyolabNews.watchUrl(full);
        if (watchUrls.size() < 500) {
            watchUrls.put(postId, url == null ? "" : url);
        }
        return url;
    }

    // ---- 블루 아카이브 한섭 (넥슨 포럼)

    private Optional<List<Broadcast>> forum(Instant now) {
        String base = base(properties.forumUrl());
        if (base == null) {
            return Optional.empty();
        }
        List<Listed> listed = new ArrayList<>();
        boolean anyBoard = false;
        for (String board : properties.forumBoards()) {
            if (!board.matches("\\d{1,8}")) {
                continue;
            }
            JsonNode body = get(URI.create(base + "/api/v1/board/" + board
                    + "/threads?alias=bluearchive&pageNo=1&paginationType=PAGING&pageSize=30&blockSize=5&hideType=WEB"), false);
            if (body == null || !body.path("threads").isArray()) {
                continue;
            }
            anyBoard = true;
            for (JsonNode thread : body.path("threads")) {
                String id = thread.path("threadId").asString("");
                long created = thread.path("createDate").asLong(0);
                String title = thread.path("title").asString("");
                if (!id.matches("\\d{1,12}") || created <= 0 || thread.path("isDelete").asBoolean(false) || !NexonBroadcasts.isBroadcast(title)) {
                    continue;
                }
                Instant postedAt = Instant.ofEpochSecond(created);
                if (postedAt.isAfter(now.minus(FORUM_LOOKBACK))) {
                    listed.add(new Listed(id, board, title, postedAt, thread.path("modifyDate").asLong(created)));
                }
            }
        }
        if (!anyBoard) {
            return Optional.empty();
        }
        List<Broadcast> out = new ArrayList<>();
        for (Listed thread : listed) {
            List<Broadcast> read = read(base, thread);
            if (read != null) {
                out.addAll(read);
            }
        }
        // 같은 시각의 방송이 여러 공지에 나오면(다시 올린 공지) 나중 공지 것만 둔다
        Map<Instant, Broadcast> byTime = new HashMap<>();
        for (Broadcast broadcast : out) {
            byTime.merge(broadcast.startsAt(), broadcast, (a, b) -> a.postedAt().isAfter(b.postedAt()) ? a : b);
        }
        return Optional.of(byTime.values().stream()
                .sorted(Comparator.comparing(Broadcast::startsAt).reversed())
                .limit(KEEP_FORUM)
                .toList());
    }

    /** 공지 본문을 읽는다 (같은 공지는 고치지 않았으면 다시 읽지 않는다). 받지 못하면 null */
    private List<Broadcast> read(String base, Listed thread) {
        String key = thread.threadId() + ":" + thread.modified();
        List<Broadcast> known = threads.get(key);
        if (known != null) {
            return known;
        }
        JsonNode body = get(URI.create(base + "/api/v1/thread/" + thread.threadId() + "?alias=bluearchive"), false);
        if (body == null || !body.path("content").isString()) {
            return null;
        }
        String noticeUrl = base + "/bluearchive/board_view?board=" + thread.boardId() + "&thread=" + thread.threadId();
        String title = body.path("title").asString(thread.title());
        List<Broadcast> parsed = NexonBroadcasts.parse(thread.threadId(), title, body.path("content").asString(""), thread.postedAt(), noticeUrl);
        // 고친 공지는 예전 것을 지운다
        threads.keySet().removeIf(k -> k.startsWith(thread.threadId() + ":"));
        if (threads.size() < 200) {
            threads.put(key, parsed);
        }
        return parsed;
    }

    // ---- 공식 유튜브 예약 라이브 (명조는 이것만, 다른 게임은 공지를 채운다)

    /** 출처의 공식 유튜브 채널 (설정이 이상하거나 영상 페이지 주소가 없으면 null) */
    private String channel(String source) {
        if (youtube == null || !YoutubeBroadcasts.supports(source) || base(properties.youtubeUrl()) == null) {
            return null;
        }
        String id = properties.youtubeChannels().getOrDefault(source, "").strip();
        return id.matches("UC[A-Za-z0-9_-]{22}") ? id : null;
    }

    /**
     * 공지로 찾은 방송에 공식 유튜브의 예약 라이브를 더한다.
     * <ul>
     * <li>원신·스타레일·젠레스는 버전으로 맞춘다. 공지가 있으면 공지의 시각을 그대로 쓰고(연기 안내를 믿는다) 보러 가는 곳만 그 영상으로 바꾼다.
     * 공지가 아직 없는 버전은 유튜브 예약 시각으로 보여 준다
     * <li>블루 아카이브는 버전이 없어서 시작 시각이 3시간 안인 공지와 맞추고, 맞는 공지가 없으면 유튜브 방송으로 더한다
     * </ul>
     * RSS를 받지 못하면 채널의 라이브 탭 페이지(한 시간에 한 번)나 마지막으로 받은 목록으로 맞춘다
     */
    private Optional<List<Broadcast>> withYoutube(String source, List<Broadcast> notices, Instant now, int[] watchBudget) {
        String channel = channel(source);
        Optional<List<YoutubeFeed.Video>> feed = youtube.videos(channel);
        boolean fromLiveTab = false;
        if (feed.isEmpty()) {
            feed = streamsPage(source, channel, now);
            fromLiveTab = feed.isPresent();
        }
        List<YoutubeFeed.Video> videos;
        if (feed.isPresent()) {
            // 라이브 탭을 방금 받았으면 지난 방송을 채우려고 한 번 더 열지 않는다
            List<YoutubeFeed.Video> got = List.copyOf(feed.get());
            videos = withRemembered(source, fromLiveTab ? got : withPastStreams(source, channel, got, now), now);
            lastVideos.put(source, videos);
        } else if (lastVideos.containsKey(source)) {
            videos = lastVideos.get(source);
        } else if (YOUTUBE_ONLY.contains(source)) {
            // 명조·메이플스토리·실버 팰리스·로스트아크는 유튜브가 유일한 출처라 한 번도 받지 못했으면 받지 못한 것으로 둔다
            return Optional.empty();
        } else {
            videos = List.of();
        }
        String game = source.startsWith("bluearchive") ? "bluearchive" : source;
        String region = BA_KR.equals(source) ? "kr" : BA_JP.equals(source) ? "jp" : null;
        List<Broadcast> merged = new ArrayList<>(notices);
        // 공지에 있는 가장 새 버전 (그보다 옛 버전은 끝난 방송이라 유튜브에서 더하지 않는다)
        String newestNotice = notices.stream().map(b -> b.id().substring(b.id().lastIndexOf('-') + 1)).filter(v -> v.matches("\\d{1,2}\\.\\d{1,2}"))
                .max(BroadcastService::compareVersions).orElse(null);
        // 보여 주는 만큼만 (오래된 방송 영상은 열지 않는다)
        List<YoutubeBroadcasts.Candidate> picked = YoutubeBroadcasts.candidates(source, videos);
        if (YoutubeBroadcasts.versioned(source)) {
            // 새 버전부터 (기억해 둔 옛 방송이 새 방송보다 먼저 자리를 차지하지 않게)
            picked = picked.stream().sorted((a, b) -> compareVersions(b.version(), a.version())).toList();
        }
        for (YoutubeBroadcasts.Candidate candidate : picked.stream().limit(HoyolabNews.KEEP).toList()) {
            if (YoutubeBroadcasts.versioned(source)) {
                String id = game + "-" + candidate.version();
                int index = indexOf(merged, b -> b.id().equals(id));
                if (index >= 0) {
                    merged.set(index, withVideo(merged.get(index), candidate));
                    continue;
                }
                if (newestNotice != null && compareVersions(candidate.version(), newestNotice) <= 0) {
                    continue;
                }
                Instant start = youtubeStart(candidate.videoId(), now, watchBudget);
                if (start != null || !candidate.published().isBefore(now.minus(UNKNOWN_SHOWN))) {
                    merged.add(new Broadcast(id, game, null, candidate.title(), start, candidate.watchUrl(), null, postedAt(candidate, start)));
                }
                continue;
            }
            // 블루 아카이브: 시각을 알아야 공지와 맞출 수 있다
            Instant start = youtubeStart(candidate.videoId(), now, watchBudget);
            if (start == null) {
                continue;
            }
            int index = indexOf(merged, b -> b.startsAt() != null && Duration.between(b.startsAt(), start).abs().compareTo(SAME_BROADCAST) <= 0);
            if (index >= 0) {
                merged.set(index, withVideo(merged.get(index), candidate));
            } else {
                merged.add(new Broadcast(source + "-yt-" + candidate.videoId(), game, region, candidate.title(), start, candidate.watchUrl(), null,
                        postedAt(candidate, start)));
            }
        }
        // 어느 채널 목록에도 없고 기억해 둔 방송도 아닌 영상은 잊는다
        Set<String> listed = new HashSet<>();
        lastVideos.values().forEach(list -> list.forEach(video -> listed.add(video.id())));
        broadcastVideos.values().forEach(kept -> listed.addAll(kept.keySet()));
        videoStarts.keySet().retainAll(listed);
        return Optional.of(merged.stream().sorted(Comparator.comparing(Broadcast::postedAt).reversed()).limit(HoyolabNews.KEEP).toList());
    }

    /**
     * 명조·실버 팰리스·로스트아크: 기억해 둔 것까지 합쳐 아는 방송이 PAST_WANTED개보다 적으면 채널의 라이브 탭에서 지난 방송을 찾아 목록 뒤에 붙인다.
     * 처음 켰을 때나 방송 영상이 RSS에서 밀려난 뒤 서버를 처음 켠 때에 지난 방송이 비지 않게 한다. 라이브 탭은 PAST_EVERY에 한 번만 열고,
     * 유튜브가 확인 페이지로 돌려보낸 동안에는 열지 않는다. 시작 시각은 다른 방송처럼 영상 페이지에서 읽는다
     */
    private List<YoutubeFeed.Video> withPastStreams(String source, String channel, List<YoutubeFeed.Video> fresh, Instant now) {
        if (!WUWA.equals(source) && !SILVER_PALACE.equals(source) && !LOST_ARK.equals(source)) {
            return fresh;
        }
        Set<String> ids = new HashSet<>();
        fresh.forEach(video -> ids.add(video.id()));
        // RSS에 있는 방송만 센다. 기억해 둔 방송은 세지 않는다: 2026-11-28에 예전에 잘못 고른 옛 방송(2.6~3.2)을 기억해 두고는
        // "셋 넘게 안다"며 라이브 탭을 다시 열지 않아서 최근 방송(3.3~3.8)이 빠져 있었다. 그래서 RSS에 방송이 모자라면 하루에 한 번은 연다
        Set<String> versions = new HashSet<>();
        YoutubeBroadcasts.candidates(source, fresh).forEach(candidate -> versions.add(broadcastKey(candidate)));
        Instant last = pastAt.get(source);
        if (versions.size() >= PAST_WANTED || last != null && now.isBefore(last.plus(PAST_EVERY)) || youtubePaused(now)) {
            return fresh;
        }
        pastAt.put(source, now);
        URI uri = streamsUri(source, channel);
        List<YoutubeFeed.Video> streams = YoutubeBroadcasts.streamsPage(page(uri, YoutubeBroadcasts.LANGUAGES.get(source), now), now);
        Map<String, YoutubeFeed.Video> byId = new HashMap<>();
        streams.forEach(video -> byId.putIfAbsent(video.id(), video));
        List<YoutubeFeed.Video> out = new ArrayList<>(fresh);
        int added = 0;
        // 새 방송부터, 모르는 버전만 PAST_WANTED개까지 (RSS에 있는 옛 방송 때문에 새 방송을 덜 채우지 않게 더한 것만 센다)
        for (YoutubeBroadcasts.Candidate candidate : YoutubeBroadcasts.candidates(source, streams)) {
            if (added >= PAST_WANTED) {
                break;
            }
            if (!ids.contains(candidate.videoId()) && versions.add(broadcastKey(candidate))) {
                out.add(byId.get(candidate.videoId()));
                added++;
            }
        }
        if (added > 0) {
            log.info("broadcasts: added {} past {} broadcast(s) from the channel's live tab", added, source);
        }
        return List.copyOf(out);
    }

    /** 같은 방송인지 가리는 값: 버전이 있으면 버전, 없으면(실버 팰리스) 영상 */
    private static String broadcastKey(YoutubeBroadcasts.Candidate candidate) {
        return candidate.version() != null ? candidate.version() : candidate.videoId();
    }

    /** DB에 적어 둔 방송 영상과 시작 시각을 처음 받기 전에 한 번 되살린다 */
    private void restore(Instant now) {
        if (restored || store == null) {
            return;
        }
        restored = true;
        try {
            for (BroadcastVideos.Row row : store.all()) {
                broadcastVideos.computeIfAbsent(row.source(), k -> new ConcurrentHashMap<>()).putIfAbsent(row.video().id(), new Seen(row.video(), row.seenAt()));
                savedAt.put(row.video().id(), row.seenAt());
                if (row.startsAt() != null) {
                    // 예약된 방송은 다음에 받을 때 한 번 다시 본다 (꺼져 있던 동안 미뤄졌을 수 있다). 끝난 방송은 다시 열지 않는다
                    videoStarts.putIfAbsent(row.video().id(), new WatchCheck(row.startsAt(), now));
                }
            }
        } catch (RuntimeException e) {
            log.warn("broadcasts: could not read remembered videos ({})", e.getClass().getSimpleName());
        }
    }

    /** 고른 방송 영상을 DB에 적는다 (처음 볼 때와 그 뒤 SAVE_EVERY마다 마지막으로 본 때를 고친다) */
    private void save(String source, YoutubeFeed.Video video, Instant now) {
        Instant saved = savedAt.get(video.id());
        if (store == null || saved != null && now.isBefore(saved.plus(SAVE_EVERY))) {
            return;
        }
        try {
            store.save(source, video, now);
            savedAt.put(video.id(), now);
            WatchCheck known = videoStarts.get(video.id());
            if (known != null && known.start() != null) {
                store.start(video.id(), known.start());
            }
        } catch (RuntimeException e) {
            log.warn("broadcasts: could not remember a video ({})", e.getClass().getSimpleName());
        }
    }

    private void saveStart(String videoId, Instant start) {
        if (store == null) {
            return;
        }
        try {
            store.start(videoId, start);
        } catch (RuntimeException e) {
            log.warn("broadcasts: could not remember a start time ({})", e.getClass().getSimpleName());
        }
    }

    private void forget(String source, String videoId) {
        savedAt.remove(videoId);
        if (store == null) {
            return;
        }
        try {
            store.forget(source, videoId);
        } catch (RuntimeException e) {
            log.warn("broadcasts: could not forget a video ({})", e.getClass().getSimpleName());
        }
    }

    /** 새로 받은 영상 뒤에, 전에 방송으로 골랐는데 이번 목록에는 없는 영상을 붙인다 (최근에 본 것부터) */
    private List<YoutubeFeed.Video> withRemembered(String source, List<YoutubeFeed.Video> fresh, Instant now) {
        Map<String, Seen> kept = broadcastVideos.computeIfAbsent(source, k -> new ConcurrentHashMap<>());
        Set<String> picked = new HashSet<>();
        YoutubeBroadcasts.candidates(source, fresh).forEach(candidate -> picked.add(candidate.videoId()));
        Set<String> freshIds = new HashSet<>();
        for (YoutubeFeed.Video video : fresh) {
            freshIds.add(video.id());
            if (picked.contains(video.id())) {
                kept.put(video.id(), new Seen(video, now));
                save(source, video, now);
            }
        }
        List<String> forgotten = new ArrayList<>();
        kept.values().stream().filter(seen -> seen.at().isBefore(now.minus(BROADCAST_MEMORY))).forEach(seen -> forgotten.add(seen.video().id()));
        forgotten.forEach(kept::remove);
        List<Seen> older = kept.values().stream().filter(seen -> !freshIds.contains(seen.video().id()))
                .sorted(Comparator.comparing(Seen::at).reversed()).toList();
        older.stream().skip(BROADCAST_MEMORY_SIZE).forEach(seen -> {
            kept.remove(seen.video().id());
            forgotten.add(seen.video().id());
        });
        forgotten.forEach(id -> forget(source, id));
        List<YoutubeFeed.Video> out = new ArrayList<>(fresh);
        older.stream().limit(BROADCAST_MEMORY_SIZE).forEach(seen -> out.add(seen.video()));
        return List.copyOf(out);
    }

    /**
     * 유튜브에만 있는 방송의 "올린 때" (최근 몇 개를 고르는 데 쓴다). RSS의 예약한 때를 쓰되, 라이브 탭에서 읽어 올린 때를 모르면
     * 끝난 방송은 시작 시각으로 둔다 (오래된 방송이 공지보다 앞에 오지 않게)
     */
    private static Instant postedAt(YoutubeBroadcasts.Candidate candidate, Instant start) {
        if (start != null && (candidate.published().equals(YoutubeBroadcasts.UNKNOWN_PUBLISHED) || start.isBefore(candidate.published()))) {
            return start;
        }
        return candidate.published();
    }

    /** "3.10" > "3.9" */
    static int compareVersions(String a, String b) {
        String[] x = a.split("\\.");
        String[] y = b.split("\\.");
        int major = Integer.compare(Integer.parseInt(x[0]), Integer.parseInt(y[0]));
        return major != 0 ? major : Integer.compare(Integer.parseInt(x[1]), Integer.parseInt(y[1]));
    }

    /** 공지의 보러 가는 곳이 없거나 채널이면 유튜브 영상으로 */
    private static Broadcast withVideo(Broadcast notice, YoutubeBroadcasts.Candidate candidate) {
        if (!YoutubeBroadcasts.needsVideo(notice.watchUrl())) {
            return notice;
        }
        return new Broadcast(notice.id(), notice.game(), notice.region(), notice.title(), notice.startsAt(), candidate.watchUrl(), notice.noticeUrl(),
                notice.postedAt());
    }

    private static int indexOf(List<Broadcast> broadcasts, java.util.function.Predicate<Broadcast> match) {
        for (int i = 0; i < broadcasts.size(); i++) {
            if (match.test(broadcasts.get(i))) {
                return i;
            }
        }
        return -1;
    }

    /**
     * 영상의 방송 시작 시각. 시작한 방송은 다시 보지 않고, 예약된 방송은 6시간마다(미뤄졌는지)와 시작 30분 전에,
     * 읽지 못했으면 1시간 뒤에 다시 본다. 한 번 받을 때 모든 게임을 합쳐 WATCH_PER_REFRESH개까지만 연다
     */
    private Instant youtubeStart(String videoId, Instant now, int[] watchBudget) {
        WatchCheck known = videoStarts.get(videoId);
        boolean due = known == null || (known.start() == null || known.start().isAfter(now)) && !now.isBefore(known.nextCheck());
        if (due && watchBudget[0] > 0 && !youtubePaused(now)) {
            watchBudget[0]--;
            Instant read = watchStart(videoId, now);
            Instant before = known == null ? null : known.start();
            // 읽지 못하면 예전에 읽은 시각을 그대로 쓴다
            known = read != null ? new WatchCheck(read, recheckAt(read, now)) : new WatchCheck(before, now.plus(WATCH_RETRY));
            videoStarts.put(videoId, known);
            if (read != null && !read.equals(before)) {
                saveStart(videoId, read);
            }
        }
        return known == null ? null : known.start();
    }

    /** 예약된 방송을 다시 볼 때: 6시간 뒤, 그 전에 시작 30분 전이 오면 그때 한 번 더 (막판에 미뤄졌는지) */
    private static Instant recheckAt(Instant start, Instant now) {
        Instant later = now.plus(WATCH_RECHECK);
        Instant beforeStart = start.minus(WATCH_LAST_LOOK);
        return beforeStart.isAfter(now) && beforeStart.isBefore(later) ? beforeStart : later;
    }

    /** 영상 페이지의 방송 시작 시각. 받지 못하거나(유튜브가 확인 페이지로 돌리는 경우 포함) 없으면 null */
    private Instant watchStart(String videoId, Instant now) {
        URI uri = UriComponentsBuilder.fromUriString(base(properties.youtubeUrl()) + "/watch").queryParam("v", videoId).build().toUri();
        return YoutubeBroadcasts.startOf(page(uri, null, now));
    }

    /** 유튜브가 확인 페이지로 돌려보냈으면 YOUTUBE_PAUSE 동안 유튜브 페이지를 열지 않는다 (우회하지 않고 기다린다) */
    private boolean youtubePaused(Instant now) {
        Instant until = youtubePausedUntil;
        return until != null && now.isBefore(until);
    }

    /**
     * 채널 "라이브" 탭 주소. 화면 언어(hl)와 지역(gl)을 정해 둔다: 정하지 않으면 유튜브가 제목을 자동 번역해서 주는데
     * ("『Myeongjo: Wuthering Wave』 Version 3.8 Preview Special Broadcast", 버전 번호가 틀린 것도 있다) 그러면 방송을 알아보지 못한다
     */
    private URI streamsUri(String source, String channel) {
        String language = YoutubeBroadcasts.LANGUAGES.getOrDefault(source, "ko-KR,ko;q=0.9");
        String tag = language.split(",")[0].strip();
        String hl = tag.split("-")[0];
        String gl = tag.contains("-") ? tag.substring(tag.indexOf('-') + 1) : "KR";
        return URI.create(base(properties.youtubeUrl()) + "/channel/" + channel + "/streams?hl=" + hl + "&gl=" + gl);
    }

    /**
     * RSS를 받지 못했을 때 채널 "라이브" 탭 페이지의 라이브. 채널마다 한 시간에 한 번만 연다 (그 사이에는 마지막으로 받은 목록을 쓴다)
     */
    private Optional<List<YoutubeFeed.Video>> streamsPage(String source, String channel, Instant now) {
        Instant last = streamsAt.get(source);
        if (last != null && now.isBefore(last.plus(STREAMS_EVERY)) || youtubePaused(now)) {
            return Optional.empty();
        }
        streamsAt.put(source, now);
        URI uri = streamsUri(source, channel);
        List<YoutubeFeed.Video> videos = YoutubeBroadcasts.streamsPage(page(uri, YoutubeBroadcasts.LANGUAGES.get(source), now), now);
        if (videos.isEmpty()) {
            return Optional.empty();
        }
        log.info("broadcasts: youtube rss unavailable for {}, read the channel's live tab instead", source);
        return Optional.of(videos);
    }

    /**
     * 유튜브 페이지 (앞쪽 WATCH_PAGE_MAX만). 받지 못하면 null. 확인 페이지로 돌려보내거나(3xx) 너무 자주 묻는다고 하면(429)
     * YOUTUBE_PAUSE 동안 유튜브 페이지를 열지 않는다
     *
     * @param language 받을 언어 (Accept-Language). null이면 보내지 않는다
     */
    private String page(URI uri, String language, Instant now) {
        try {
            RestClient.RequestHeadersSpec<?> request = restClient.get().uri(uri);
            if (language != null) {
                request = request.header("Accept-Language", language);
            }
            return request.exchange((req, response) -> {
                int status = response.getStatusCode().value();
                if (response.getStatusCode().is3xxRedirection() || status == 429) {
                    if (!youtubePaused(now)) {
                        log.info("broadcasts: youtube asked to verify ({}), not opening youtube pages for {}h", status, YOUTUBE_PAUSE.toHours());
                    }
                    youtubePausedUntil = now.plus(YOUTUBE_PAUSE);
                    return null;
                }
                if (!response.getStatusCode().is2xxSuccessful()) {
                    return null;
                }
                try (var in = response.getBody()) {
                    return new String(in.readNBytes(WATCH_PAGE_MAX), StandardCharsets.UTF_8);
                }
            });
        } catch (RestClientException | IllegalArgumentException e) {
            log.debug("youtube page unavailable: {}", e.getClass().getSimpleName());
            return null;
        }
    }

    // ---- 블루 아카이브 일섭 (bluearchive.jp 공지, 페스·주년 방송만)

    private Optional<List<Broadcast>> yostar() {
        String base = base(properties.yostarUrl());
        JsonNode body = get(URI.create(base + "/api/news/list?typeId=0&pageNum=50&pageIndex=1"), false);
        List<Broadcast> parsed = YostarBroadcasts.parse(body);
        return parsed == null ? Optional.empty() : Optional.of(parsed);
    }

    // ---- 이터널 리턴 (스팀 공지 한국어판의 방송 안내)

    private Optional<List<Broadcast>> eternalReturn() {
        String url = eternalReturnUrl();
        if (url == null) {
            // 공지 주소를 비워 두면 공식 유튜브만 본다
            return Optional.of(List.of());
        }
        JsonNode body = get(URI.create(url), false);
        if (body == null || !body.path("events").isArray()) {
            return Optional.empty();
        }
        return Optional.of(List.copyOf(EternalReturnBroadcasts.parse(EternalReturnNotices.parse(body, ETERNAL_RETURN_APP))));
    }

    /** 이터널 리턴 공지 목록 주소 (https만, 이상하면 null) */
    private String eternalReturnUrl() {
        String value = properties.eternalReturnUrl() == null ? "" : properties.eternalReturnUrl().strip();
        return value.matches("https://[^\\s#]+") ? value : null;
    }

    // ----

    /** 주소 앞부분 (http(s)만, 끝의 / 없이). 설정이 이상하면 null */
    private static String base(String url) {
        String value = url == null ? "" : url.strip();
        if (!value.matches("https?://[^\\s?#]+")) {
            return null;
        }
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    private JsonNode get(URI uri, boolean hoyolab) {
        try {
            RestClient.RequestHeadersSpec<?> request = restClient.get().uri(uri);
            if (hoyolab) {
                request = request.header("x-rpc-language", "ko-kr");
            }
            // JSON은 UTF-8이다 (charset을 빼고 보내도 글자가 깨지지 않게 바이트로 받는다)
            byte[] body = request.retrieve().body(byte[].class);
            return body == null ? null : JsonMapper.shared().readTree(body);
        } catch (RestClientException | JacksonException | IllegalArgumentException e) {
            log.debug("broadcast source unavailable: {}", e.getClass().getSimpleName());
            return null;
        }
    }
}
