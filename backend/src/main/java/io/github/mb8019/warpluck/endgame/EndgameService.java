package io.github.mb8019.warpluck.endgame;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 스타레일 고난이도 콘텐츠(혼돈의 기억·허구 이야기·종말의 환영) 일정. HoYoLAB 공식 공지에서 최근 버전 업데이트 안내 몇 편을
 * refresh(기본 6시간)마다 읽어 두고, 화면은 받아 둔 것을 본다. 지금 열린 기수가 지난 버전 공지에만 있을 때가 있어서 여러 편을 합친다.
 * 같은 기수가 두 공지에 있으면 새 공지 것을 쓴다. 이미 읽은 공지 본문은 다시 받지 않는다.
 */
@Component
public class EndgameService implements SchedulingConfigurer {

    private static final Logger log = LoggerFactory.getLogger(EndgameService.class);
    static final String GAME = "starrail";
    /** HoYoLAB 게임 번호 (스타레일) */
    private static final int GID = 6;
    /** 끝난 지 이보다 오래된 기수는 뺀다 */
    private static final Duration KEEP_AFTER_END = Duration.ofDays(14);

    private record State(List<EndgameSchedule.Season> seasons, Instant checkedAt, boolean stale) {
    }

    private record Notice(String postId, Instant postedAt) {
    }

    private final RestClient restClient;
    private final EndgameProperties properties;
    private final Clock clock;
    /** 공지 번호 → 읽은 기수 (공지 본문은 바뀌지 않는다) */
    private final Map<String, List<EndgameSchedule.Season>> read = new ConcurrentHashMap<>();
    private volatile State state = new State(List.of(), null, false);

    @Autowired
    public EndgameService(RestClient endgameRestClient, EndgameProperties properties) {
        this(endgameRestClient, properties, Clock.systemUTC());
    }

    EndgameService(RestClient restClient, EndgameProperties properties, Clock clock) {
        this.restClient = restClient;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        if (properties.enabled()) {
            registrar.addFixedDelayTask(new FixedDelayTask(this::scheduled, properties.checkEvery(), Duration.ofSeconds(15)));
        }
    }

    void scheduled() {
        try {
            tick();
        } catch (RuntimeException e) {
            log.warn("endgame schedule check failed: {}", e.getClass().getSimpleName());
        }
    }

    /** 받을 때가 됐으면(또는 지난번에 받지 못했으면) 받는다 */
    void tick() {
        if (!properties.enabled()) {
            return;
        }
        Instant now = clock.instant();
        State current = state;
        if (current.checkedAt() == null || current.stale() || !now.isBefore(current.checkedAt().plus(properties.refresh()))) {
            refresh(now);
        }
    }

    void refresh(Instant now) {
        State current = state;
        List<Notice> notices = notices();
        if (notices == null) {
            state = new State(current.seasons(), current.checkedAt(), true);
            log.info("endgame schedule unavailable: notice list");
            return;
        }
        boolean complete = true;
        // 새 공지부터 넣어서, 같은 기수(콘텐츠·시작)는 새 공지 것이 남게 한다
        Map<String, EndgameSchedule.Season> merged = new LinkedHashMap<>();
        for (Notice notice : notices) {
            List<EndgameSchedule.Season> seasons = read.get(notice.postId());
            if (seasons == null) {
                seasons = readNotice(notice);
                if (seasons == null) {
                    complete = false;
                    continue;
                }
                read.put(notice.postId(), seasons);
            }
            for (EndgameSchedule.Season season : seasons) {
                merged.putIfAbsent(season.mode() + "@" + season.startsAt(), season);
            }
        }
        read.keySet().retainAll(notices.stream().map(Notice::postId).toList());
        if (!complete && merged.isEmpty()) {
            state = new State(current.seasons(), current.checkedAt(), true);
            return;
        }
        List<EndgameSchedule.Season> seasons = merged.values().stream()
                .filter(season -> season.endsAt().isAfter(now.minus(KEEP_AFTER_END)))
                .sorted(Comparator.comparing(EndgameSchedule.Season::startsAt).thenComparing(EndgameSchedule.Season::mode))
                .toList();
        state = new State(seasons, now, !complete);
        log.info("endgame schedule: {} seasons from {} notices", seasons.size(), notices.size());
    }

    /** 화면에 줄 일정 (받아 둔 것) */
    public EndgameSchedule schedule() {
        State current = state;
        return new EndgameSchedule(GAME, current.seasons(), current.checkedAt(), current.stale() && current.checkedAt() != null);
    }

    /** 공지 탭에서 최근 버전 업데이트 안내 (새것 먼저, 최대 notices편). 목록을 못 받으면 null */
    private List<Notice> notices() {
        URI uri = UriComponentsBuilder.fromUriString(base() + "/community/post/wapi/getNewsList")
                .queryParam("gids", GID)
                .queryParam("page_size", 50)
                .queryParam("type", 1)
                .build()
                .toUri();
        JsonNode body = get(uri);
        if (body == null || body.path("retcode").asInt(-1) != 0 || !body.path("data").path("list").isArray()) {
            return null;
        }
        List<Notice> out = new ArrayList<>();
        for (JsonNode item : body.path("data").path("list")) {
            JsonNode post = item.path("post");
            String id = post.path("post_id").asString("");
            long created = post.path("created_at").asLong(0);
            if (id.matches("\\d{1,15}") && created > 0 && StarRailEndgame.isUpdateNotice(post.path("subject").asString(""))) {
                out.add(new Notice(id, Instant.ofEpochSecond(created)));
            }
        }
        return out.stream().sorted(Comparator.comparing(Notice::postedAt).reversed()).limit(properties.notices()).toList();
    }

    private List<EndgameSchedule.Season> readNotice(Notice notice) {
        URI uri = UriComponentsBuilder.fromUriString(base() + "/community/post/wapi/getPostFull")
                .queryParam("post_id", notice.postId())
                .build()
                .toUri();
        JsonNode body = get(uri);
        JsonNode post = body == null ? null : body.path("data").path("post").path("post");
        if (post == null || body.path("retcode").asInt(-1) != 0 || !post.path("content").isString()) {
            return null;
        }
        return List.copyOf(StarRailEndgame.seasons(post.path("content").asString(""), notice.postedAt()));
    }

    private String base() {
        String value = properties.hoyolabUrl() == null ? "" : properties.hoyolabUrl().strip();
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    private JsonNode get(URI uri) {
        try {
            // JSON은 UTF-8이다 (charset을 빼고 보내도 글자가 깨지지 않게 바이트로 받는다)
            byte[] body = restClient.get().uri(uri).header("x-rpc-language", "ko-kr").retrieve().body(byte[].class);
            return body == null ? null : JsonMapper.shared().readTree(body);
        } catch (RestClientException | JacksonException | IllegalArgumentException e) {
            log.debug("hoyolab notice unavailable: {}", e.getClass().getSimpleName());
            return null;
        }
    }
}
