package io.github.mb8019.warpluck.lostark;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * 로스트아크 소식. 공식 홈페이지의 진행 중 이벤트·점검·공지 목록을 refresh(기본 30분)마다 받아 두고, 화면은 받아 둔 것을 본다.
 * 점검 공지는 본문도 열어 점검 시간을 읽는다 (다 끝난 점검은 다시 열지 않는다).
 * 수요일 정기 점검 동안에는 홈페이지도 닫혀서 받지 못한다: 그때는 예전 것을 그대로 보여 준다
 */
@Component
public class LostArkNewsService implements SchedulingConfigurer {

    private static final Logger log = LoggerFactory.getLogger(LostArkNewsService.class);
    static final String EVENTS = "/News/Event/Now";
    static final String MAINTENANCE = "/News/Notice/List?noticetype=inspection";
    static final String NOTICES = "/News/Notice/List?noticetype=notice";
    /** 이벤트 목록은 한 쪽에 여섯 개씩이다 */
    static final int EVENT_PAGES = 5;
    /** 점검이 끝나는 때가 지나도 이만큼은 공지를 다시 읽는다 (연장) */
    static final Duration EXTENDED_WITHIN = Duration.ofHours(12);
    static final int SHOWN_MAINTENANCE = 4;
    static final int SHOWN_NOTICES = 10;
    private static final int PAGE_MAX = 2 * 1024 * 1024;

    /** 받아 둔 것. 통째로 바꿔 끼운다 */
    private record State(List<LostArkPages.Item> events, List<LostArkNews.Maintenance> maintenance, List<LostArkPages.Post> notices, Instant checkedAt,
            boolean stale) {
    }

    private final RestClient restClient;
    private final LostArkProperties properties;
    private final Clock clock;
    private volatile State state = new State(List.of(), List.of(), List.of(), null, false);
    private boolean failing;

    @Autowired
    public LostArkNewsService(RestClient lostArkRestClient, LostArkProperties properties) {
        this(lostArkRestClient, properties, Clock.systemUTC());
    }

    LostArkNewsService(RestClient restClient, LostArkProperties properties, Clock clock) {
        this.restClient = restClient;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        if (properties.enabled()) {
            registrar.addFixedDelayTask(new FixedDelayTask(this::scheduled, properties.checkEvery(), Duration.ofSeconds(9)));
        }
    }

    void scheduled() {
        try {
            tick();
        } catch (RuntimeException e) {
            log.warn("lostark news check failed: {}", e.getClass().getSimpleName());
        }
    }

    /** 받을 때가 됐으면(또는 지난번에 못 받은 목록이 있으면) 받는다 */
    void tick() {
        State current = state;
        Instant now = clock.instant();
        if (!properties.enabled()
                || current.checkedAt() != null && !current.stale() && now.isBefore(current.checkedAt().plus(properties.refresh()))) {
            return;
        }
        List<LostArkPages.Item> events = events();
        List<LostArkPages.Post> checks = posts(MAINTENANCE, "check");
        List<LostArkPages.Post> notices = posts(NOTICES, "notice");
        Checked maintenance = checks == null ? new Checked(current.maintenance(), false) : maintenance(checks, current.maintenance(), now);
        boolean missing = events == null || !maintenance.complete() || notices == null;
        boolean nothing = events == null && checks == null && notices == null;
        state = new State(events == null ? current.events() : events, maintenance.list(),
                notices == null ? current.notices() : notices, nothing ? current.checkedAt() : now, missing);
        if (missing != failing) {
            failing = missing;
            log.info("lostark news: {}", missing ? "not every list was received" : "received again");
        }
    }

    /** 진행 중 이벤트 모두 (쪽마다). 한 쪽이라도 못 받으면 null: 빠진 이벤트가 끝난 것처럼 보이지 않게 */
    private List<LostArkPages.Item> events() {
        Map<String, LostArkPages.Item> out = new LinkedHashMap<>();
        for (int page = 1; page <= EVENT_PAGES; page++) {
            List<LostArkPages.Item> items = LostArkPages.events(get(EVENTS + "?page=" + page));
            if (items == null) {
                return null;
            }
            int before = out.size();
            items.forEach(item -> out.putIfAbsent(item.event().id(), item));
            if (out.size() == before) {
                break;
            }
        }
        return List.copyOf(out.values());
    }

    /** 그 갈래의 공지 (최신 먼저, "점검 완료 안내"는 점검 갈래에서 뺀다). 못 받았거나 하나도 없으면 null */
    private List<LostArkPages.Post> posts(String path, String category) {
        List<LostArkPages.Post> posts = LostArkPages.notices(get(path));
        if (posts == null) {
            return null;
        }
        List<LostArkPages.Post> out = posts.stream().filter(post -> post.category().equals(category))
                .filter(post -> !path.equals(MAINTENANCE) || !post.title().contains("완료"))
                .sorted(Comparator.comparing(LostArkPages.Post::postedAt).reversed()).toList();
        return out.isEmpty() ? null : out;
    }

    /** @param complete 목록과 읽어야 할 본문을 모두 받았는지 (못 받은 것이 있으면 곧 다시 받는다) */
    private record Checked(List<LostArkNews.Maintenance> list, boolean complete) {
    }

    /** 점검 공지마다 점검 시간. 끝난 지 한참 지난 점검은 다시 읽지 않고, 나머지는 받을 때마다 읽는다 (끝날 때쯤 연장되기도 한다) */
    private Checked maintenance(List<LostArkPages.Post> posts, List<LostArkNews.Maintenance> before, Instant now) {
        Map<String, LostArkNews.Maintenance> known = new HashMap<>();
        before.forEach(one -> known.put(one.id(), one));
        List<LostArkNews.Maintenance> out = new ArrayList<>();
        boolean complete = true;
        for (LostArkPages.Post post : posts.subList(0, Math.min(posts.size(), SHOWN_MAINTENANCE))) {
            LostArkNews.Maintenance old = known.get(post.path());
            Instant start = old == null ? null : old.startsAt();
            Instant end = old == null ? null : old.endsAt();
            if (end == null || end.plus(EXTENDED_WITHIN).isAfter(now)) {
                String body = get(post.path());
                complete &= body != null;
                Instant[] times = LostArkPages.maintenance(body);
                if (times != null) {
                    start = times[0];
                    end = times[1];
                }
            }
            out.add(new LostArkNews.Maintenance(post.path(), post.title(), LostArkPages.SITE + post.path(), post.postedAt(), start, end));
        }
        return new Checked(List.copyOf(out), complete);
    }

    private String get(String path) {
        try {
            byte[] body = restClient.get().uri(URI.create(properties.siteUrl() + path)).header("Accept-Language", "ko-KR,ko;q=0.9").retrieve()
                    .body(byte[].class);
            return body == null || body.length > PAGE_MAX ? null : new String(body, java.nio.charset.StandardCharsets.UTF_8);
        } catch (RestClientException | IllegalArgumentException e) {
            return null;
        }
    }

    /** 화면에 보여 줄 것 (받아 둔 것만 본다) */
    public LostArkNews news() {
        State current = state;
        Instant now = clock.instant();
        return new LostArkNews(events(current, false, now), events(current, true, now), current.maintenance(),
                current.notices().stream().limit(SHOWN_NOTICES)
                        .map(post -> new LostArkNews.Notice(post.path(), post.title(), LostArkPages.SITE + post.path(), post.postedAt())).toList(),
                current.checkedAt(), current.checkedAt() != null && current.stale());
    }

    /** 아직 남은 것, 다음 마감이 가까운 것 먼저. 이벤트는 끝났어도 보상을 받을 수 있으면 그 마감으로 남긴다 */
    private static List<LostArkNews.Event> events(State state, boolean shop, Instant now) {
        return state.events().stream().filter(item -> item.shop() == shop).map(LostArkPages.Item::event)
                .filter(event -> event.endsAt() == null || deadline(event, now) != null)
                .sorted(Comparator.comparing(event -> deadline(event, now), Comparator.nullsLast(Comparator.naturalOrder()))).toList();
    }

    /** 다음 마감: 이벤트가 끝나는 때, 끝났으면 따로 적힌 기간 가운데 가장 먼저 끝나는 것. 남은 것이 없거나 모르면 null */
    private static Instant deadline(LostArkNews.Event event, Instant now) {
        return event.endsAt() == null || event.endsAt().isAfter(now) ? event.endsAt()
                : event.extra().stream().map(LostArkNews.Extra::endsAt).filter(now::isBefore).min(Comparator.naturalOrder()).orElse(null);
    }
}
