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
 * <li>명조: 공식 유튜브 채널 RSS의 "Version X.X Preview Special Broadcast" 라이브. 시작 시각은 영상 페이지에서 한 번 읽어 기억한다
 * </ul>
 * 한 곳을 받지 못하면 그곳은 예전 것을 그대로 두고 retryAfter 뒤에 다시 해 본다.
 */
@Component
public class BroadcastService implements SchedulingConfigurer {

    private static final Logger log = LoggerFactory.getLogger(BroadcastService.class);
    /** 특별방송 화면이 있는 게임 */
    public static final List<String> GAMES = List.of("genshin", "starrail", "zzz", "wuwa", "bluearchive");
    /** HoYoLAB 게임 번호 */
    private static final Map<String, Integer> GIDS = Map.of("genshin", 2, "starrail", 6, "zzz", 8);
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
    /** 명조 방송 영상 페이지에서 읽은 시작 시각 (null = 아직 읽지 못함)과 다음에 다시 확인할 때 */
    private record WatchCheck(Instant start, Instant nextCheck) {
    }

    private final Map<String, WatchCheck> wuwaStarts = new ConcurrentHashMap<>();
    /** 명조: 시작 시각을 읽지 못했으면 이만큼 뒤에 다시, 예약된 방송은 이만큼마다 다시 확인한다 (유튜브에 자주 묻지 않게) */
    private static final Duration WATCH_RETRY = Duration.ofHours(1);
    private static final Duration WATCH_RECHECK = Duration.ofHours(6);
    private static final Duration WATCH_LAST_LOOK = Duration.ofMinutes(30);
    /** 한 번 받을 때 영상 페이지를 여는 최대 수 */
    private static final int WATCH_PER_REFRESH = 2;
    /** 영상 페이지는 이만큼만 읽는다 (시작 시각은 앞쪽에 있다) */
    private static final int WATCH_PAGE_MAX = 4 * 1024 * 1024;
    /** 시작 시각을 아직 모르는 명조 방송은 예약한 지 이만큼 안에만 보여 준다 */
    private static final Duration WUWA_UNKNOWN_SHOWN = Duration.ofDays(21);
    private volatile State state = new State(Map.of(), Map.of(), null, null, Set.of());
    /** HoYoLAB 공지 번호 → 본문에서 찾은 방송 주소 ("" = 찾지 못함) */
    private final Map<String, String> watchUrls = new ConcurrentHashMap<>();
    /** 넥슨 포럼 "공지 번호:고친 시각" → 읽은 방송 */
    private final Map<String, List<Broadcast>> threads = new ConcurrentHashMap<>();

    @Autowired
    public BroadcastService(RestClient broadcastRestClient, BroadcastProperties properties, BroadcastNotifier notifier, YoutubeFeed youtube) {
        this(broadcastRestClient, properties, notifier, youtube, Clock.systemUTC());
    }

    BroadcastService(RestClient restClient, BroadcastProperties properties, BroadcastNotifier notifier, Clock clock) {
        this(restClient, properties, notifier, null, clock);
    }

    BroadcastService(RestClient restClient, BroadcastProperties properties, BroadcastNotifier notifier, YoutubeFeed youtube, Clock clock) {
        this.restClient = restClient;
        this.properties = properties;
        this.notifier = notifier;
        this.youtube = youtube;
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

    /** 받는 출처 (일섭은 주소가 있을 때만) */
    private List<String> sources() {
        List<String> out = new ArrayList<>(List.of("genshin", "starrail", "zzz", BA_KR));
        if (base(properties.yostarUrl()) != null) {
            out.add(BA_JP);
        }
        if (wuwaChannel() != null && youtube != null && base(properties.youtubeWatchUrl()) != null) {
            out.add(WUWA);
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
        State current = state;
        Map<String, List<Broadcast>> next = new HashMap<>(current.byGame());
        Map<String, Instant> checked = new HashMap<>(current.checked());
        Set<String> failed = new HashSet<>(current.failed());
        for (String source : which) {
            Optional<List<Broadcast>> got = switch (source) {
                case BA_KR -> forum(now);
                case BA_JP -> yostar();
                case WUWA -> wuwa(now);
                default -> GIDS.containsKey(source) ? hoyolab(source) : Optional.empty();
            };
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
        if (checkedAt == null && WUWA.equals(game) && !sources().contains(WUWA)) {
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

    // ---- 명조 (공식 유튜브 예약 라이브)

    private String wuwaChannel() {
        String id = properties.wuwaChannelId() == null ? "" : properties.wuwaChannelId().strip();
        return id.matches("UC[A-Za-z0-9_-]{22}") ? id : null;
    }

    private Optional<List<Broadcast>> wuwa(Instant now) {
        Optional<List<YoutubeFeed.Video>> videos = youtube.videos(wuwaChannel());
        if (videos.isEmpty()) {
            return Optional.empty();
        }
        List<WuwaBroadcasts.Candidate> candidates = WuwaBroadcasts.candidates(videos.get());
        int opened = 0;
        List<Broadcast> out = new ArrayList<>();
        for (WuwaBroadcasts.Candidate candidate : candidates) {
            if (out.size() >= HoyolabNews.KEEP) {
                break;
            }
            WatchCheck known = wuwaStarts.get(candidate.videoId());
            // 시작한 방송은 다시 보지 않는다. 예약된 방송은 6시간마다(미뤄졌는지), 읽지 못했으면 1시간 뒤에 다시 본다
            boolean due = known == null
                    || (known.start() == null || known.start().isAfter(now)) && !now.isBefore(known.nextCheck());
            if (due && opened < WATCH_PER_REFRESH) {
                opened++;
                Instant read = watchStart(candidate.videoId());
                Instant before = known == null ? null : known.start();
                known = read != null ? new WatchCheck(read, recheckAt(read, now)) : new WatchCheck(before, now.plus(WATCH_RETRY));
                wuwaStarts.put(candidate.videoId(), known);
            }
            Instant start = known == null ? null : known.start();
            if (start == null && candidate.published().isBefore(now.minus(WUWA_UNKNOWN_SHOWN))) {
                continue;
            }
            out.add(new Broadcast("wuwa-" + candidate.version(), WUWA, null, WuwaBroadcasts.title(candidate.version()), start,
                    WuwaBroadcasts.watchUrl(candidate.videoId()), null, candidate.published()));
        }
        // 목록에서 빠진 영상은 잊는다
        wuwaStarts.keySet().retainAll(candidates.stream().map(WuwaBroadcasts.Candidate::videoId).toList());
        return Optional.of(List.copyOf(out));
    }

    /** 예약된 방송을 다시 볼 때: 6시간 뒤, 그 전에 시작 30분 전이 오면 그때 한 번 더 (막판에 미뤄졌는지) */
    private static Instant recheckAt(Instant start, Instant now) {
        Instant later = now.plus(WATCH_RECHECK);
        Instant beforeStart = start.minus(WATCH_LAST_LOOK);
        return beforeStart.isAfter(now) && beforeStart.isBefore(later) ? beforeStart : later;
    }

    /** 영상 페이지의 방송 시작 시각. 받지 못하거나(유튜브가 확인 페이지로 돌리는 경우 포함) 없으면 null */
    private Instant watchStart(String videoId) {
        try {
            URI uri = UriComponentsBuilder.fromUriString(base(properties.youtubeWatchUrl())).queryParam("v", videoId).build().toUri();
            String html = restClient.get().uri(uri).exchange((request, response) -> {
                if (!response.getStatusCode().is2xxSuccessful()) {
                    return null;
                }
                try (var in = response.getBody()) {
                    return new String(in.readNBytes(WATCH_PAGE_MAX), StandardCharsets.UTF_8);
                }
            });
            return WuwaBroadcasts.startOf(html);
        } catch (RestClientException | IllegalArgumentException e) {
            log.debug("youtube watch page unavailable: {}", e.getClass().getSimpleName());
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
