package io.github.mb8019.warpluck.income;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 명조 공식 사이트의 버전 업데이트 내용 안내를 받아 둔다 (버전 재화 계산이 쓴다). 공지 목록 하나와 최근 버전 공지 몇 편만 읽는다.
 * 받지 못하면 예전에 받은 것을 그대로 두고 stale로 알린다.
 */
@Service
public class WuwaNoticeService implements SchedulingConfigurer {

    private static final Logger log = LoggerFactory.getLogger(WuwaNoticeService.class);
    /** 이보다 큰 응답은 읽지 않는다 (공지 목록은 100KB쯤, 공지 한 편은 100KB 안쪽이다) */
    private static final int MAX_BODY = 4_000_000;
    /** 버전 하나의 길이로 믿을 수 있는 범위 (공지가 빠진 채 이어 붙으면 두 배가 된다) */
    private static final Duration SHORTEST = Duration.ofDays(20);
    private static final Duration LONGEST = Duration.ofDays(70);

    /**
     * @param versions  최근 버전 (새것 먼저. 지난 버전의 끝은 다음 버전의 시작)
     * @param checkedAt 마지막으로 받은 때 (아직 못 받았으면 null)
     * @param stale     최근 확인에 실패해서 예전에 받은 것을 보여 주는 중인지
     */
    public record Known(List<GameVersion> versions, Instant checkedAt, boolean stale) {
    }

    /** 같은 버전의 안내가 여럿이면 번호가 큰 것(나중에 올라온 것)부터 */
    private record Listed(int version, List<String> ids, Map<String, String> titles) {
    }

    private final RestClient restClient;
    private final WuwaIncomeProperties properties;
    private final Clock clock;
    /** 읽은 공지 (공지 번호 → 버전). 가장 새 공지는 고쳐질 수 있어서 받을 때마다 다시 읽는다 */
    private final Map<String, GameVersion> read = new ConcurrentHashMap<>();
    private volatile Known known = new Known(List.of(), null, false);
    private volatile boolean failed;

    @Autowired
    public WuwaNoticeService(RestClient wuwaIncomeRestClient, WuwaIncomeProperties properties) {
        this(wuwaIncomeRestClient, properties, Clock.systemUTC());
    }

    WuwaNoticeService(RestClient restClient, WuwaIncomeProperties properties, Clock clock) {
        this.restClient = restClient;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        if (properties.enabled()) {
            registrar.addFixedDelayTask(new FixedDelayTask(this::scheduled, properties.checkEvery(), Duration.ofSeconds(25)));
        }
    }

    void scheduled() {
        try {
            tick();
        } catch (RuntimeException e) {
            log.warn("wuwa version notice check failed: {}", e.getClass().getSimpleName());
        }
    }

    /** 받을 때가 됐으면(또는 지난번에 받지 못했으면) 받는다 */
    void tick() {
        if (!properties.enabled()) {
            return;
        }
        Instant now = clock.instant();
        Known current = known;
        if (current.checkedAt() == null || failed || !now.isBefore(current.checkedAt().plus(properties.refresh())) || awaitingNewVersion(current, now)) {
            refresh(now);
        }
    }

    /** 가장 새 버전이 끝날 때가 지났는데 새 버전 공지를 아직 못 받았는지 (그때는 받는 간격을 기다리지 않는다) */
    private static boolean awaitingNewVersion(Known current, Instant now) {
        if (current.versions().isEmpty()) {
            return false;
        }
        Instant end = current.versions().get(0).endsAt();
        return end != null && !now.isBefore(end);
    }

    private void refresh(Instant now) {
        List<Listed> listed = listing();
        Known current = known;
        // 목록을 못 받았거나, 가진 것보다 못한 목록(버전 공지가 하나도 없거나 더 옛 버전만 있는)이면 바꾸지 않는다
        if (listed == null || (!current.versions().isEmpty() && (listed.isEmpty() || listed.get(0).version() < current.versions().get(0).number()))) {
            fail();
            return;
        }
        List<GameVersion> versions = new ArrayList<>();
        boolean usedOld = false;
        for (int i = 0; i < listed.size(); i++) {
            Listed notice = listed.get(i);
            GameVersion version = i == 0 ? null : cached(notice);
            if (version == null) {
                version = article(notice);
                if (version == null && i == 0) {
                    // 가장 새 공지를 이번에 못 읽었으면 지난번에 읽은 것을 쓰되, 곧 다시 해 본다
                    version = cached(notice);
                    usedOld = version != null;
                }
                if (version == null) {
                    // 못 받은 공지가 있으면 이번에는 바꾸지 않는다 (버전이 빠진 채로 이어 붙이면 기간이 틀린다)
                    fail();
                    return;
                }
            }
            versions.add(version);
        }
        // 지난 버전은 다음 버전 점검이 시작할 때 끝난다. 그 길이가 터무니없으면(사이의 공지가 목록에 없으면) 거기서부터 버린다
        for (int i = 1; i < versions.size(); i++) {
            GameVersion version = versions.get(i);
            Instant end = versions.get(i - 1).startsAt();
            if (end.isBefore(version.startsAt().plus(SHORTEST)) || end.isAfter(version.startsAt().plus(LONGEST))) {
                versions = new ArrayList<>(versions.subList(0, i));
                break;
            }
            versions.set(i, version.withEnd(end, false));
        }
        failed = usedOld;
        known = usedOld && current.checkedAt() != null ? new Known(List.copyOf(versions), current.checkedAt(), true) : new Known(List.copyOf(versions), now, usedOld);
    }

    private GameVersion cached(Listed notice) {
        for (String id : notice.ids()) {
            GameVersion version = read.get(id);
            if (version != null) {
                return version;
            }
        }
        return null;
    }

    private void fail() {
        failed = true;
        Known current = known;
        known = new Known(current.versions(), current.checkedAt(), current.checkedAt() != null);
    }

    /** 버전 재화 계산이 쓰는 최근 버전 (받아 둔 것) */
    public Known versions() {
        return known;
    }

    /** 공지 목록에서 최근 버전 업데이트 내용 안내 (새 버전 먼저, 최대 notices편). 목록을 못 받으면 null */
    private List<Listed> listing() {
        JsonNode body = get(base() + "/ArticleMenu.json");
        if (body == null || !body.isArray()) {
            return null;
        }
        Map<Integer, Map<String, String>> byVersion = new java.util.HashMap<>();
        for (JsonNode item : body) {
            String id = item.path("articleId").asString("");
            String title = item.path("articleTitle").asString("");
            int version = WuwaVersionNotice.version(title);
            if (version < 0 || !id.matches("\\d{1,9}")) {
                continue;
            }
            byVersion.computeIfAbsent(version, key -> new java.util.HashMap<>()).put(id, title);
        }
        return byVersion.entrySet().stream()
                .map(entry -> new Listed(entry.getKey(),
                        entry.getValue().keySet().stream().sorted(Comparator.comparingLong((String id) -> Long.parseLong(id)).reversed()).limit(3).toList(),
                        Map.copyOf(entry.getValue())))
                .sorted(Comparator.comparingInt(Listed::version).reversed())
                .limit(properties.notices())
                .toList();
    }

    /** 그 버전의 안내를 읽는다 (같은 버전의 안내가 여럿이면 읽히는 것이 나올 때까지 나중 것부터). 읽은 것은 기억해 둔다 */
    private GameVersion article(Listed notice) {
        for (String id : notice.ids()) {
            JsonNode body = get(base() + "/article/" + id + ".json");
            if (body == null || !body.path("articleContent").isString()) {
                continue;
            }
            GameVersion version = WuwaVersionNotice.read(notice.titles().get(id), body.path("articleContent").asString(""));
            if (version != null && version.number() == notice.version()) {
                read.put(id, version);
                return version;
            }
        }
        return null;
    }

    private String base() {
        String value = properties.noticeUrl() == null ? "" : properties.noticeUrl().strip();
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    private JsonNode get(String url) {
        try {
            // JSON은 UTF-8이다 (charset을 빼고 보내도 글자가 깨지지 않게 바이트로 받는다)
            byte[] body = restClient.get().uri(URI.create(url)).retrieve().body(byte[].class);
            return body == null || body.length > MAX_BODY ? null : JsonMapper.shared().readTree(body);
        } catch (RestClientException | JacksonException | IllegalArgumentException e) {
            log.debug("wuwa notice unavailable: {}", e.getClass().getSimpleName());
            return null;
        }
    }
}
