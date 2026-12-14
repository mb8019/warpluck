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
import java.util.Optional;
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
 * <p>
 * 이상 중재는 버전마다 바뀐다: 그 버전 공지가 올라온 때부터 다음 버전 공지가 올라온 때까지. 아직 다음 버전 공지가 없으면
 * 다음 버전의 "업데이트 점검 예고"(보통 이틀 전에 올라온다)의 점검 시각까지, 그것도 없으면 끝을 모른다(null).
 * 그 점검 시각이 지났는데 새 버전 공지를 아직 못 받았으면 refresh를 기다리지 않고 checkEvery마다 목록을 다시 본다.
 */
@Component
public class EndgameService implements SchedulingConfigurer {

    private static final Logger log = LoggerFactory.getLogger(EndgameService.class);
    static final String GAME = "starrail";
    /** HoYoLAB 게임 번호 (스타레일) */
    private static final int GID = 6;
    /** 끝난 지 이보다 오래된 기수는 뺀다 */
    private static final Duration KEEP_AFTER_END = Duration.ofDays(14);

    /**
     * @param seasons     화면에 주는 기수 (끝난 지 오래된 것은 뺀 것)
     * @param allSeasons  읽은 공지의 모든 기수 (버전 재화 계산이 지난 버전에도 쓴다)
     * @param versions    읽은 공지의 버전 (새것 먼저)
     * @param nextVersion 다음 버전 점검이 시작하는 때 (점검 예고가 아직 없으면 null)
     * @param nextLabel   공지 목록에 이름이 보이는 다음 버전 ("4.8". 아직 안 보이면 null)
     */
    private record State(List<EndgameSchedule.Season> seasons, List<EndgameSchedule.Season> allSeasons, List<StarRailVersion> versions,
            Instant nextVersion, String nextLabel, Instant checkedAt, boolean stale) {

        State asStale() {
            return new State(seasons, allSeasons, versions, nextVersion, nextLabel, checkedAt, true);
        }
    }

    private record Notice(String postId, Instant postedAt, int version, String subject) {
    }

    /** 공지 한 편에서 읽은 것 (version은 못 읽었으면 null) */
    private record Read(List<EndgameSchedule.Season> seasons, StarRailVersion version) {
    }

    /** 최근 버전 업데이트 안내(새것 먼저), 가장 새 업데이트 점검 예고(없으면 null), 목록의 제목에 보이는 가장 새 버전 번호(없으면 -1) */
    private record Listing(List<Notice> updates, Notice maintenance, int newestMentioned) {
    }

    /**
     * 버전 재화 계산이 쓰는 것
     *
     * @param versions    최근 버전 (새것 먼저). 끝나는 때를 공지에서 못 읽은 버전은 다음 버전이 시작한 때로 채운다
     * @param seasons     읽은 공지의 모든 기수 (시작 순)
     * @param nextVersion 다음 버전 점검이 시작하는 때 (모르면 null)
     * @param nextLabel   다음 버전 이름 ("4.8". 모르면 null)
     */
    public record Versions(List<StarRailVersion> versions, List<EndgameSchedule.Season> seasons, Instant nextVersion, String nextLabel,
            Instant checkedAt, boolean stale) {
    }

    private final RestClient restClient;
    private final EndgameProperties properties;
    private final Clock clock;
    /** 공지 번호 → 읽은 것 (공지 본문은 바뀌지 않는다) */
    private final Map<String, Read> read = new ConcurrentHashMap<>();
    /** 점검 예고 번호 → 점검 시각 (본문에서 못 찾았으면 빈 값) */
    private final Map<String, Optional<Instant>> maintenance = new ConcurrentHashMap<>();
    private volatile State state = new State(List.of(), List.of(), List.of(), null, null, null, false);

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
        if (current.checkedAt() == null || current.stale() || !now.isBefore(current.checkedAt().plus(properties.refresh()))
                || awaitingNewVersion(current, now)) {
            refresh(now);
        }
    }

    /** 다음 버전 점검이 시작됐는데 새 버전 공지를 아직 못 받았는지 (가장 새 이상 중재 기수의 끝이 지났는지) */
    private static boolean awaitingNewVersion(State current, Instant now) {
        return current.seasons().stream()
                .filter(season -> StarRailEndgame.ARBITRATION.equals(season.mode()))
                .max(Comparator.comparing(EndgameSchedule.Season::startsAt))
                .map(latest -> latest.endsAt() != null && !now.isBefore(latest.endsAt()))
                .orElse(false);
    }

    void refresh(Instant now) {
        State current = state;
        Listing listing = notices();
        if (listing == null) {
            state = current.asStale();
            log.info("endgame schedule unavailable: notice list");
            return;
        }
        List<Notice> notices = listing.updates();
        boolean complete = true;
        // 새 공지부터 넣어서, 같은 기수(콘텐츠·시작)는 새 공지 것이 남게 한다
        Map<String, EndgameSchedule.Season> merged = new LinkedHashMap<>();
        List<StarRailVersion> versions = new ArrayList<>();
        for (Notice notice : notices) {
            Read found = read.get(notice.postId());
            if (found == null) {
                found = readNotice(notice);
                if (found == null) {
                    complete = false;
                    continue;
                }
                read.put(notice.postId(), found);
            }
            for (EndgameSchedule.Season season : found.seasons()) {
                merged.putIfAbsent(season.mode() + "@" + season.startsAt(), season);
            }
            if (found.version() != null) {
                versions.add(found.version());
            }
        }
        read.keySet().retainAll(notices.stream().map(Notice::postId).toList());
        if (!complete && merged.isEmpty()) {
            state = current.asStale();
            return;
        }
        // 이상 중재: 다음 버전 공지가 올라온 때 끝난다. 가장 새 버전은 다음 버전 점검 예고의 점검 시각까지 (모르면 null)
        Instant nextVersion = null;
        Notice preview = listing.maintenance();
        if (preview != null && !notices.isEmpty() && preview.version() > notices.get(0).version()) {
            Optional<Instant> at = maintenance.get(preview.postId());
            if (at == null) {
                at = readMaintenance(preview);
                if (at != null) {
                    maintenance.put(preview.postId(), at);
                }
            }
            if (at == null) {
                complete = false;
            } else {
                nextVersion = at.orElse(null);
            }
        }
        maintenance.keySet().retainAll(preview == null ? List.of() : List.of(preview.postId()));
        List<EndgameSchedule.Season> withEnds = new ArrayList<>();
        for (EndgameSchedule.Season season : merged.values()) {
            if (!StarRailEndgame.ARBITRATION.equals(season.mode())) {
                withEnds.add(season);
                continue;
            }
            Instant end = notices.stream().map(Notice::postedAt).filter(posted -> posted.isAfter(season.startsAt())).min(Comparator.naturalOrder())
                    .orElse(nextVersion != null && nextVersion.isAfter(season.startsAt()) ? nextVersion : null);
            withEnds.add(new EndgameSchedule.Season(season.mode(), season.title(), season.name(), season.startsAt(), end));
        }
        List<EndgameSchedule.Season> all = withEnds.stream()
                .sorted(Comparator.comparing(EndgameSchedule.Season::startsAt).thenComparing(EndgameSchedule.Season::mode))
                .toList();
        List<EndgameSchedule.Season> seasons = all.stream()
                .filter(season -> season.endsAt() == null || season.endsAt().isAfter(now.minus(KEEP_AFTER_END)))
                .toList();
        String nextLabel = !versions.isEmpty() && listing.newestMentioned() > versions.get(0).number()
                ? listing.newestMentioned() / 100 + "." + listing.newestMentioned() % 100
                : null;
        state = new State(seasons, all, withVersionEnds(versions, nextVersion), nextVersion, nextLabel, now, !complete);
        log.info("endgame schedule: {} seasons from {} notices", seasons.size(), notices.size());
    }

    /**
     * 끝나는 때를 공지에서 못 읽은 버전은 그다음 버전이 시작한 때로(가장 새 버전은 다음 버전 점검 예고의 시각으로) 채운다.
     * versions는 새것 먼저
     */
    private static List<StarRailVersion> withVersionEnds(List<StarRailVersion> versions, Instant nextVersion) {
        List<StarRailVersion> out = new ArrayList<>();
        for (int i = 0; i < versions.size(); i++) {
            StarRailVersion version = versions.get(i);
            Instant next = i == 0 ? nextVersion : versions.get(i - 1).startsAt();
            boolean known = version.endsAt() != null && version.endsAt().isAfter(version.startsAt());
            out.add(known || next == null || !next.isAfter(version.startsAt()) ? version : version.withEnd(next));
        }
        return List.copyOf(out);
    }

    /** 화면에 줄 일정 (받아 둔 것) */
    public EndgameSchedule schedule() {
        State current = state;
        return new EndgameSchedule(GAME, current.seasons(), current.checkedAt(), current.stale() && current.checkedAt() != null);
    }

    /** 버전 재화 계산이 쓰는 최근 버전과 기수 (받아 둔 것) */
    public Versions versions() {
        State current = state;
        return new Versions(current.versions(), current.allSeasons(), current.nextVersion(), current.nextLabel(), current.checkedAt(),
                current.stale() && current.checkedAt() != null);
    }

    /** 공지 탭에서 최근 버전 업데이트 안내 (새것 먼저, 최대 notices편)와 가장 새 점검 예고. 목록을 못 받으면 null */
    private Listing notices() {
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
        List<Notice> updates = new ArrayList<>();
        List<Notice> previews = new ArrayList<>();
        int newest = -1;
        for (JsonNode item : body.path("data").path("list")) {
            JsonNode post = item.path("post");
            String id = post.path("post_id").asString("");
            long created = post.path("created_at").asLong(0);
            String subject = post.path("subject").asString("");
            if (!id.matches("\\d{1,15}") || created <= 0) {
                continue;
            }
            // "4.8 버전 상점 신상 출시"처럼 다음 버전 이름은 버전 업데이트 안내보다 먼저 보인다
            newest = Math.max(newest, StarRailEndgame.version(subject));
            if (StarRailEndgame.isUpdateNotice(subject)) {
                updates.add(new Notice(id, Instant.ofEpochSecond(created), StarRailEndgame.version(subject), subject));
            } else if (StarRailEndgame.isMaintenanceNotice(subject)) {
                previews.add(new Notice(id, Instant.ofEpochSecond(created), StarRailEndgame.version(subject), subject));
            }
        }
        Comparator<Notice> newestFirst = Comparator.comparing(Notice::postedAt).reversed();
        return new Listing(updates.stream().sorted(newestFirst).limit(properties.notices()).toList(),
                previews.stream().sorted(newestFirst).findFirst().orElse(null), newest);
    }

    /** 점검 예고 본문의 점검 시각. 받지 못하면 null, 받았는데 시각이 없으면 빈 값 */
    private Optional<Instant> readMaintenance(Notice notice) {
        JsonNode post = post(notice.postId());
        if (post == null) {
            return null;
        }
        // 점검 예고는 content가 비어 있고(언어 이름만) 글이 structured_content에 있다
        String text = StarRailEndgame.deltaText(post.path("structured_content").asString(""));
        if (text.isBlank()) {
            text = String.join("\n", StarRailEndgame.lines(post.path("content").asString("")));
        }
        return Optional.ofNullable(StarRailEndgame.maintenanceStart(text));
    }

    private Read readNotice(Notice notice) {
        JsonNode post = post(notice.postId());
        if (post == null || !post.path("content").isString()) {
            return null;
        }
        String content = post.path("content").asString("");
        return new Read(List.copyOf(StarRailEndgame.seasons(content, notice.postedAt())),
                StarRailVersionNotice.read(notice.subject(), content, notice.postedAt()));
    }

    /** 글 하나 (data.post.post). 받지 못하면 null */
    private JsonNode post(String postId) {
        URI uri = UriComponentsBuilder.fromUriString(base() + "/community/post/wapi/getPostFull")
                .queryParam("post_id", postId)
                .build()
                .toUri();
        JsonNode body = get(uri);
        if (body == null || body.path("retcode").asInt(-1) != 0) {
            return null;
        }
        JsonNode post = body.path("data").path("post").path("post");
        return post.isObject() ? post : null;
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
