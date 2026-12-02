package io.github.mb8019.warpluck.maplestory;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 메이플스토리 소식 화면. 넥슨 Open API의 공지 목록 셋(공지사항, 업데이트, 진행 중 이벤트)을 refresh(기본 30분)마다 받아 두고,
 * 화면은 받아 둔 것을 본다 (화면을 연다고 넥슨에 묻지 않는다). 한 목록을 받지 못하면 그 목록은 예전 것을 그대로 보여 주고
 * 그 목록만 다시 해 본다 (checkEvery 뒤부터, 잇달아 실패하면 간격을 늘려서). 썬데이 메이플 공지는 본문도 받아서 글로 적힌 혜택을 읽는다 (올린 뒤 고쳐지는 일이 있어 몇 시간마다 다시 읽는다).
 * 요청 수는 하루(한국 날짜) 한도 안에서만 보낸다: 개발 단계 키는 하루 1,000번까지다.
 */
@Component
public class MapleNewsService implements SchedulingConfigurer {

    private static final Logger log = LoggerFactory.getLogger(MapleNewsService.class);
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final String KEY_HEADER = "x-nxopen-api-key";
    static final int EVENTS = 30;
    static final int MAINTENANCE = 8;
    static final int UPDATES = 5;
    /** 썬데이 공지의 본문을 다시 읽는 간격 */
    static final Duration DETAIL_REFRESH = Duration.ofHours(6);

    /** 썬데이 공지 본문에서 읽은 것 */
    private record Detail(List<String> benefits, String topic, Instant readAt) {
    }

    /** 목록 셋의 이름 */
    private enum Feed {
        NOTICES("/maplestory/v1/notice", "notice", NexonNotices.SITE),
        UPDATES("/maplestory/v1/notice-update", "update_notice", NexonNotices.SITE),
        EVENTS("/maplestory/v1/notice-event", "event_notice", NexonNotices.EVENT_SITE);

        private final String path;
        private final String field;
        private final String fallback;

        Feed(String path, String field, String fallback) {
            this.path = path;
            this.field = field;
            this.fallback = fallback;
        }
    }

    /**
     * 받아 둔 것. 통째로 바꿔 끼운다
     *
     * @param lists     목록마다 마지막으로 받은 것
     * @param missing   지난번에 받지 못한 목록
     * @param checkedAt 한 목록이라도 마지막으로 받은 때
     * @param fullAt    세 목록을 모두 물어본 마지막 때 (받았든 못 받았든)
     * @param failures  잇달아 못 받은 횟수 (다시 해 보는 간격을 늘리는 데 쓴다)
     * @param triedAt   마지막으로 물어본 때
     */
    private record State(Map<Feed, List<NexonNotices.Post>> lists, Set<Feed> missing, Map<Long, Detail> details, Instant checkedAt, Instant fullAt,
            int failures, Instant triedAt) {

        List<NexonNotices.Post> of(Feed feed) {
            return lists.getOrDefault(feed, List.of());
        }
    }

    private final RestClient restClient;
    private final MapleProperties properties;
    private final Clock clock;
    private volatile State state = new State(Map.of(), Set.of(), Map.of(), null, null, 0, null);
    /** 오늘 한도를 다 썼다고 적은 날 (하루에 한 번만 적는다) */
    private LocalDate cappedDay;
    /** 오늘(한국 날짜) 보낸 요청 수 */
    private LocalDate callDay;
    private int calls;

    @Autowired
    public MapleNewsService(RestClient nexonRestClient, MapleProperties properties) {
        this(nexonRestClient, properties, Clock.systemUTC());
    }

    MapleNewsService(RestClient restClient, MapleProperties properties, Clock clock) {
        this.restClient = restClient;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        if (properties.ready()) {
            registrar.addFixedDelayTask(new FixedDelayTask(this::scheduled, properties.checkEvery(), Duration.ofSeconds(7)));
        }
    }

    void scheduled() {
        try {
            tick();
        } catch (RuntimeException e) {
            log.warn("maplestory news check failed: {}", e.getClass().getSimpleName());
        }
    }

    /**
     * 받을 때가 됐으면 세 목록을 모두 받고, 지난번에 못 받은 목록이 있으면 그 목록만 다시 받는다.
     * 다시 해 보는 간격은 잇달아 실패할수록 늘린다(checkEvery의 1·2·4배…, refresh까지): 키가 틀렸거나 넥슨이 종일 안 될 때
     * 하루 한도를 금방 다 써서 나머지 시간에 아무것도 못 받게 되는 일이 없게 한다
     */
    void tick() {
        if (!properties.ready()) {
            return;
        }
        Instant now = clock.instant();
        State current = state;
        if (current.fullAt() == null || !now.isBefore(current.fullAt().plus(properties.refresh()))) {
            refresh(now, EnumSet.allOf(Feed.class));
        } else if (!current.missing().isEmpty() && !now.isBefore(current.triedAt().plus(retryDelay(current.failures())))) {
            refresh(now, current.missing());
        }
    }

    /** 잇달아 n번 못 받았을 때 다시 해 보기까지: checkEvery × 2^(n-1), refresh를 넘지 않게 */
    Duration retryDelay(int failures) {
        Duration delay = properties.checkEvery().multipliedBy(1L << Math.min(Math.max(failures, 1) - 1, 10));
        return delay.compareTo(properties.refresh()) > 0 ? properties.refresh() : delay;
    }

    void refresh(Instant now) {
        refresh(now, EnumSet.allOf(Feed.class));
    }

    private void refresh(Instant now, Set<Feed> which) {
        State current = state;
        boolean full = which.size() == Feed.values().length;
        Map<Feed, List<NexonNotices.Post>> lists = new EnumMap<>(Feed.class);
        lists.putAll(current.lists());
        Set<Feed> missing = EnumSet.noneOf(Feed.class);
        missing.addAll(current.missing());
        boolean any = false;
        for (Feed feed : which) {
            Optional<List<NexonNotices.Post>> got = list(feed, now);
            if (got.isPresent()) {
                lists.put(feed, got.get());
                missing.remove(feed);
                any = true;
            } else {
                missing.add(feed);
            }
        }
        // 썬데이 공지의 본문: 처음 보는 공지이거나 읽은 지 오래됐으면 다시 읽는다. 지나간 공지의 것은 버린다.
        // 못 읽었으면 다음 번(전체를 받을 때)에 다시 읽는다
        Map<Long, Detail> details = new HashMap<>();
        NexonNotices.Post sunday = sundayPost(lists.getOrDefault(Feed.EVENTS, List.of()), now);
        if (sunday != null) {
            Detail known = current.details().get(sunday.id());
            boolean fresh = known != null && now.isBefore(known.readAt().plus(DETAIL_REFRESH));
            Detail detail = fresh || !(full || which.contains(Feed.EVENTS)) ? known : detail(sunday.id(), now).orElse(known);
            if (detail != null) {
                details.put(sunday.id(), detail);
            }
        }
        state = new State(Map.copyOf(lists), Set.copyOf(missing), Map.copyOf(details), any ? now : current.checkedAt(), full ? now : current.fullAt(),
                missing.isEmpty() ? 0 : current.failures() + 1, now);
        if (!missing.isEmpty()) {
            log.info("maplestory news: not received {}", missing);
        }
    }

    /** 화면에 보여 줄 것 (받아 둔 것으로 만든다) */
    public MapleNews news() {
        if (!properties.ready()) {
            return MapleNews.unavailable();
        }
        State current = state;
        Instant now = clock.instant();
        NexonNotices.Post sundayPost = sundayPost(current.of(Feed.EVENTS), now);
        MapleNews.Sunday sunday = null;
        if (sundayPost != null) {
            Detail detail = current.details().get(sundayPost.id());
            // 날짜는 끝나는 때로 정한다 (그 일요일 23:59. 시작하는 때에 공지를 올린 금요일이 적혀 올 수도 있다)
            sunday = new MapleNews.Sunday(sundayPost.id(), sundayPost.title(), "special".equals(NexonNotices.sunday(sundayPost.title())),
                    sundayPost.endsAt().atZone(KST).toLocalDate(), sundayPost.startsAt(), sundayPost.endsAt(), sundayPost.url(),
                    detail == null ? List.of() : detail.benefits(), detail != null, detail == null ? null : detail.topic());
        }
        List<MapleNews.Event> events = current.of(Feed.EVENTS).stream()
                // 썬데이 공지는 위에 따로 보여 준다 (끝나는 때가 없어 위에 못 올린 것은 여기에 둔다)
                .filter(post -> NexonNotices.sunday(post.title()) == null || post.endsAt() == null)
                .filter(post -> post.endsAt() == null || !post.endsAt().isBefore(now))
                .sorted(Comparator.comparing(NexonNotices.Post::endsAt, Comparator.nullsLast(Comparator.naturalOrder())))
                .limit(EVENTS)
                .map(post -> new MapleNews.Event(post.id(), post.title(), post.url(), post.startsAt(), post.endsAt()))
                .toList();
        List<MapleNews.Notice> maintenance = current.of(Feed.NOTICES).stream()
                .filter(post -> NexonNotices.maintenanceKind(post.title()) != null)
                .sorted(Comparator.comparing(NexonNotices.Post::postedAt).reversed())
                .limit(MAINTENANCE)
                .map(post -> new MapleNews.Notice(post.id(), post.title(), post.url(), post.postedAt(), NexonNotices.maintenanceKind(post.title()),
                        NexonNotices.done(post.title())))
                .toList();
        List<MapleNews.Notice> updates = current.of(Feed.UPDATES).stream()
                .sorted(Comparator.comparing(NexonNotices.Post::postedAt).reversed())
                .limit(UPDATES)
                .map(post -> new MapleNews.Notice(post.id(), post.title(), post.url(), post.postedAt(), "update", false))
                .toList();
        return new MapleNews(true, sunday, events, maintenance, updates, current.checkedAt(), !current.missing().isEmpty());
    }

    /** 아직 끝나지 않은 썬데이 메이플 공지 가운데 가장 먼저 끝나는 것 (없으면 null) */
    private static NexonNotices.Post sundayPost(List<NexonNotices.Post> events, Instant now) {
        return events.stream()
                .filter(post -> NexonNotices.sunday(post.title()) != null)
                .filter(post -> post.endsAt() != null && !post.endsAt().isBefore(now))
                .min(Comparator.comparing(NexonNotices.Post::endsAt))
                .orElse(null);
    }

    private Optional<List<NexonNotices.Post>> list(Feed feed, Instant now) {
        return get(feed.path, null, now).flatMap(root -> {
            try {
                return Optional.of(NexonNotices.list(root, feed.field, feed.fallback));
            } catch (IllegalArgumentException e) {
                // 모양이 설명서와 다르다: 빈 목록으로 보이지 않게 못 받은 것으로 둔다
                log.info("maplestory news: {} has an unexpected shape", feed.path);
                return Optional.empty();
            }
        });
    }

    /** 썬데이 공지의 본문. 본문(contents)이 글이 아니면 읽지 못한 것으로 본다 (오류 응답을 "혜택 없음"으로 적어 두지 않게) */
    private Optional<Detail> detail(long id, Instant now) {
        return get("/maplestory/v1/notice-event/detail", "notice_id=" + id, now).filter(root -> root.path("contents").isString()).map(root -> {
            String contents = root.path("contents").asString();
            return new Detail(List.copyOf(NexonNotices.benefits(contents)), NexonNotices.topic(contents), now);
        });
    }

    /** 요청 하나. 오늘 한도를 다 썼거나 받지 못했으면 빈 값 (키와 응답 본문은 로그에 남기지 않는다) */
    private Optional<JsonNode> get(String path, String query, Instant now) {
        if (!spend(now)) {
            return Optional.empty();
        }
        try {
            URI uri = URI.create(properties.apiUrl() + path + (query == null ? "" : "?" + query));
            byte[] body = restClient.get().uri(uri).header(KEY_HEADER, properties.apiKey()).retrieve().body(byte[].class);
            return body == null ? Optional.empty() : Optional.of(JsonMapper.shared().readTree(body));
        } catch (RestClientResponseException e) {
            // 400(키가 틀림·점검 중), 429(호출량 초과), 503(API 점검): 숫자만 남긴다
            log.info("maplestory news: {} answered {}", path, e.getStatusCode().value());
            return Optional.empty();
        } catch (RestClientException | JacksonException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    /** 오늘 보낼 수 있는 요청이 남았으면 하나 쓴다 */
    private synchronized boolean spend(Instant now) {
        LocalDate today = now.atZone(KST).toLocalDate();
        if (!today.equals(callDay)) {
            callDay = today;
            calls = 0;
        }
        if (calls >= properties.dailyCalls()) {
            if (!today.equals(cappedDay)) {
                cappedDay = today;
                log.warn("maplestory news: reached today's limit of {} requests, waiting until tomorrow (KST)", properties.dailyCalls());
            }
            return false;
        }
        calls++;
        return true;
    }

    /** 오늘 보낸 요청 수 (테스트용) */
    synchronized int callsToday() {
        return calls;
    }
}
