package io.github.mb8019.warpluck.ggst;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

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

import io.github.mb8019.warpluck.limbus.SteamNews;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * 길티기어 -Strive- 새소식. 아크 시스템 웍스가 스팀에 올린 공식 공지를 refresh(기본 30분)마다 받아 두고, 화면은 받아 둔 것을 본다
 * (화면을 연다고 바깥에 묻지 않는다). 새 공지가 올라오면 다음 확인 때 저절로 들어온다. 받지 못하면 예전 것을 그대로 보여 주고 checkEvery 뒤에 다시 해 본다.
 */
@Component
public class GgstNewsService implements SchedulingConfigurer {

    private static final Logger log = LoggerFactory.getLogger(GgstNewsService.class);
    /** 화면에 보여 줄 공지 수 */
    static final int SHOWN = 15;
    /** 본문 앞부분 길이 */
    static final int SUMMARY = 180;

    /** 받아 둔 것. 통째로 바꿔 끼운다 */
    private record State(List<GgstNews.Announcement> announcements, Instant checkedAt, Instant attemptedAt, boolean stale) {
    }

    private final RestClient restClient;
    private final GgstNewsProperties properties;
    private final Clock clock;
    private volatile State state = new State(List.of(), null, null, false);

    @Autowired
    public GgstNewsService(RestClient ggstNewsRestClient, GgstNewsProperties properties) {
        this(ggstNewsRestClient, properties, Clock.systemUTC());
    }

    GgstNewsService(RestClient restClient, GgstNewsProperties properties, Clock clock) {
        this.restClient = restClient;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        if (properties.enabled()) {
            registrar.addFixedDelayTask(new FixedDelayTask(this::scheduled, properties.checkEvery(), Duration.ofSeconds(5)));
        }
    }

    void scheduled() {
        try {
            tick();
        } catch (RuntimeException e) {
            log.warn("ggst news check failed: {}", e.getClass().getSimpleName());
        }
    }

    /** 받을 때가 됐으면(또는 지난번에 받지 못했으면) 받는다 */
    void tick() {
        if (!properties.enabled()) {
            return;
        }
        Instant now = clock.instant();
        State current = state;
        boolean due = current.checkedAt() == null || current.stale() || !now.isBefore(current.checkedAt().plus(properties.refresh()));
        if (due) {
            refresh(now);
        }
    }

    void refresh(Instant now) {
        State current = state;
        try {
            URI uri = UriComponentsBuilder.fromUriString(properties.steamNewsUrl().strip())
                    .queryParam("appid", properties.appId())
                    .queryParam("count", properties.posts())
                    .queryParam("maxlength", 0)
                    .queryParam("feeds", "steam_community_announcements")
                    .build()
                    .toUri();
            byte[] body = restClient.get().uri(uri).retrieve().body(byte[].class);
            if (body == null) {
                throw new IllegalArgumentException("empty body");
            }
            List<GgstNews.Announcement> announcements = SteamNews.parse(JsonMapper.shared().readTree(body)).stream()
                    .limit(SHOWN)
                    .map(post -> new GgstNews.Announcement(post.gid(), post.title(), kind(post.title()), post.postedAt(),
                            SteamNews.url(properties.appId(), post.gid()), SteamNews.summary(post.contents(), SUMMARY),
                            SteamNews.firstImage(post.contents(), properties.steamImageUrl())))
                    .toList();
            state = new State(announcements, now, now, false);
        } catch (RestClientException | JacksonException | IllegalArgumentException | NullPointerException e) {
            state = new State(current.announcements(), current.checkedAt(), now, true);
            log.info("ggst news unavailable: {}", e.getClass().getSimpleName());
        }
    }

    /** 화면에 줄 새소식 (받아 둔 것) */
    public GgstNews news() {
        State current = state;
        return new GgstNews(current.announcements(), current.checkedAt(), current.stale() && current.checkedAt() != null);
    }

    /**
     * 제목으로 나눈 종류 (화면에서 한국어 꼬리표로 바꾼다). 위에 있는 것이 먼저다:
     * 점검·알려진 문제 → 트레일러 → 패치 → 새 캐릭터 → 이벤트 → 개발 칼럼 → 그 밖의 공지
     */
    static String kind(String title) {
        String t = title.toLowerCase(Locale.ROOT);
        if (t.contains("maintenance") || t.contains("issue") || t.contains("connection error") || t.contains("outage")) {
            return "issue";
        }
        if (t.matches(".*\\b(trailer|pv|teaser)\\b.*")) {
            return "video";
        }
        if (t.contains("patch") || t.matches(".*\\bver\\.?\\s*\\d.*") || t.contains("update")) {
            return "patch";
        }
        if (t.contains("dlc character") || t.contains("joins") || t.contains("starter guide") || t.contains("new character")
                || t.contains("available now")) {
            return "character";
        }
        if (t.matches(".*\\b(pass|ranked match|survey|vote|voting|anniversary|tournament|event|campaign|sale|collab\\w*)\\b.*")) {
            return "event";
        }
        if (t.contains("backyard") || t.contains("column")) {
            return "column";
        }
        return "notice";
    }
}
