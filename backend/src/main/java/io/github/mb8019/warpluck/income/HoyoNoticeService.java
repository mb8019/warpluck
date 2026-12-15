package io.github.mb8019.warpluck.income;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.HtmlUtils;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * HoYoLAB 공식 공지에서 한 게임의 버전 업데이트 안내와 점검 예고를 받아 둔다 (버전 재화 계산이 쓴다).
 * 공지 목록 하나와 최근 버전 안내 몇 편, 다음 버전의 점검 예고 한 편만 읽는다. 받지 못하면 예전에 받은 것을 그대로 두고 stale로 알린다.
 */
public class HoyoNoticeService implements SchedulingConfigurer {

    private static final Logger log = LoggerFactory.getLogger(HoyoNoticeService.class);
    private static final int MAX_BODY = 4_000_000;
    private static final int MIN_CONTENT = 40;
    /** 버전 하나의 길이로 믿을 수 있는 범위 (공지가 빠진 채 이어 붙으면 두 배가 된다) */
    private static final Duration SHORTEST = Duration.ofDays(20);
    private static final Duration LONGEST = Duration.ofDays(70);

    /** 게임마다 다른 공지 읽는 법 */
    interface Reader {

        /** 버전 업데이트 안내의 제목이면 그 버전(702), 아니면 -1 */
        int updateVersion(String subject);

        /** 업데이트 점검 예고의 제목이면 그 버전, 아니면 -1 */
        int previewVersion(String subject);

        /** 버전 업데이트 안내에서 읽은 버전 (끝은 비워 둔다). 못 읽으면 null */
        GameVersion read(String subject, String html, Instant postedAt);

        /** 점검 예고에 적힌 점검 시작. 못 읽으면 null */
        Instant previewStart(String html);
    }

    /** 같은 버전의 글이 여럿이면 나중에 올라온 것부터 */
    private record Listed(int version, List<Post> posts) {
    }

    private record Post(String id, String subject, Instant postedAt) {
    }

    private record Listing(List<Listed> updates, List<Listed> previews) {
    }

    private final RestClient restClient;
    private final HoyoIncomeProperties properties;
    private final boolean enabled;
    private final String game;
    private final int gid;
    private final Reader reader;
    private final Clock clock;
    /** 읽은 안내 (글 번호 → 버전). 가장 새 안내는 고쳐질 수 있어서 받을 때마다 다시 읽는다 */
    private final Map<String, GameVersion> read = new ConcurrentHashMap<>();
    private volatile KnownVersions known = new KnownVersions(List.of(), null, false);
    private volatile boolean failed;

    /**
     * @param gid HoYoLAB의 게임 번호 (원신 2)
     */
    HoyoNoticeService(RestClient restClient, HoyoIncomeProperties properties, boolean enabled, String game, int gid, Reader reader, Clock clock) {
        this.restClient = restClient;
        this.properties = properties;
        this.enabled = enabled;
        this.game = game;
        this.gid = gid;
        this.reader = reader;
        this.clock = clock;
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        if (enabled) {
            registrar.addFixedDelayTask(new FixedDelayTask(this::scheduled, properties.checkEvery(), Duration.ofSeconds(35)));
        }
    }

    void scheduled() {
        try {
            tick();
        } catch (RuntimeException e) {
            log.warn("{} version notice check failed: {}", game, e.getClass().getSimpleName());
        }
    }

    /** 받을 때가 됐으면(또는 지난번에 받지 못했으면) 받는다 */
    void tick() {
        if (!enabled) {
            return;
        }
        Instant now = clock.instant();
        KnownVersions current = known;
        if (current.checkedAt() == null || failed || !now.isBefore(current.checkedAt().plus(properties.refresh())) || awaitingNewVersion(current, now)) {
            refresh(now);
        }
    }

    /** 가장 새 버전이 끝날 때가 지났는데 새 버전 안내를 아직 못 받았는지 (그때는 받는 간격을 기다리지 않는다) */
    private static boolean awaitingNewVersion(KnownVersions current, Instant now) {
        if (current.versions().isEmpty()) {
            return false;
        }
        Instant end = current.versions().get(0).endsAt();
        return end != null && !now.isBefore(end);
    }

    private void refresh(Instant now) {
        Listing listing = listing();
        KnownVersions current = known;
        List<Listed> listed = listing == null ? null : listing.updates();
        // 목록을 못 받았거나, 가진 것보다 못한 목록(버전 안내가 하나도 없거나 더 옛 버전만 있는)이면 바꾸지 않는다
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
                version = update(notice);
                if (version == null && i == 0) {
                    // 가장 새 안내를 이번에 못 읽었으면 지난번에 읽은 것을 쓰되, 곧 다시 해 본다
                    version = cached(notice);
                    usedOld = version != null;
                }
                if (version == null) {
                    // 못 받은 안내가 있으면 이번에는 바꾸지 않는다 (버전이 빠진 채로 이어 붙이면 기간이 틀린다)
                    fail();
                    return;
                }
            }
            versions.add(version);
        }
        // 지난 버전은 다음 버전 점검이 시작할 때 끝난다. 그 길이가 터무니없으면(사이의 안내가 목록에 없으면) 거기서부터 버린다
        for (int i = 1; i < versions.size(); i++) {
            GameVersion version = versions.get(i);
            Instant end = versions.get(i - 1).startsAt();
            if (!plausible(version.startsAt(), end)) {
                versions = new ArrayList<>(versions.subList(0, i));
                break;
            }
            versions.set(i, version.withEnd(end, false));
        }
        // 목록이 지난번보다 짧게 왔으면(안내가 목록에서 밀려났거나 일부만 왔으면) 가지고 있던 지난 버전을 이어 붙인다
        if (!versions.isEmpty()) {
            GameVersion oldest = versions.get(versions.size() - 1);
            for (GameVersion before : current.versions()) {
                if (before.number() < oldest.number() && before.endsAt() != null && before.endsAt().equals(oldest.startsAt())) {
                    versions.add(before);
                    oldest = before;
                }
            }
        }
        // 가장 새 버전은 다음 버전의 점검 예고가 올라와 있으면 그 점검이 시작할 때 끝난다
        boolean previewFailed = false;
        // (공지에 끝나는 때가 적혀 있는 게임은 그대로 둔다)
        if (!versions.isEmpty() && versions.get(0).endsAt() == null) {
            GameVersion newest = versions.get(0);
            Listed preview = listing.previews().stream().filter(candidate -> candidate.version() > newest.number()).findFirst().orElse(null);
            Instant end = preview == null ? null : previewStart(preview);
            if (end == null || !plausible(newest.startsAt(), end)) {
                // 예고를 못 읽었으면 곧 다시 해 본다. 예고가 목록에 없거나 시각이 이상해도 지난번에 읽은 끝은 지킨다
                previewFailed = preview != null && end == null;
                GameVersion before = current.versions().isEmpty() ? null : current.versions().get(0);
                end = before != null && before.number() == newest.number() && !before.estimatedEnd() ? before.endsAt() : null;
            }
            if (end != null && plausible(newest.startsAt(), end)) {
                versions.set(0, newest.withEnd(end, false));
            }
        }
        failed = usedOld || previewFailed;
        known = usedOld && current.checkedAt() != null ? new KnownVersions(List.copyOf(versions), current.checkedAt(), true)
                : new KnownVersions(List.copyOf(versions), now, usedOld);
    }

    private static boolean plausible(Instant start, Instant end) {
        return !end.isBefore(start.plus(SHORTEST)) && !end.isAfter(start.plus(LONGEST));
    }

    private GameVersion cached(Listed notice) {
        for (Post post : notice.posts()) {
            GameVersion version = read.get(post.id());
            if (version != null) {
                return version;
            }
        }
        return null;
    }

    private void fail() {
        failed = true;
        KnownVersions current = known;
        known = new KnownVersions(current.versions(), current.checkedAt(), current.checkedAt() != null);
    }

    /** 버전 재화 계산이 쓰는 최근 버전 (받아 둔 것) */
    public KnownVersions versions() {
        return known;
    }

    /** 공지 탭의 최근 버전 업데이트 안내(새 버전 먼저, 최대 notices편)와 점검 예고(새 버전 먼저). 목록을 못 받으면 null */
    private Listing listing() {
        URI uri = UriComponentsBuilder.fromUriString(base() + "/community/post/wapi/getNewsList")
                .queryParam("gids", gid)
                .queryParam("page_size", 50)
                .queryParam("type", 1)
                .build()
                .toUri();
        JsonNode body = get(uri);
        if (body == null || body.path("retcode").asInt(-1) != 0 || !body.path("data").path("list").isArray()) {
            return null;
        }
        Map<Integer, List<Post>> updates = new HashMap<>();
        Map<Integer, List<Post>> previews = new HashMap<>();
        for (JsonNode item : body.path("data").path("list")) {
            JsonNode post = item.path("post");
            String id = post.path("post_id").asString("");
            long created = post.path("created_at").asLong(0);
            String subject = post.path("subject").asString("");
            if (!id.matches("\\d{1,15}") || created <= 0 || created > 99_999_999_999L) {
                continue;
            }
            int update = reader.updateVersion(subject);
            int preview = update >= 0 ? -1 : reader.previewVersion(subject);
            if (update >= 0) {
                updates.computeIfAbsent(update, key -> new ArrayList<>()).add(new Post(id, subject, Instant.ofEpochSecond(created)));
            } else if (preview >= 0) {
                previews.computeIfAbsent(preview, key -> new ArrayList<>()).add(new Post(id, subject, Instant.ofEpochSecond(created)));
            }
        }
        return new Listing(sorted(updates).stream().limit(properties.notices()).toList(), sorted(previews));
    }

    private static List<Listed> sorted(Map<Integer, List<Post>> byVersion) {
        return byVersion.entrySet().stream()
                .map(entry -> new Listed(entry.getKey(),
                        entry.getValue().stream().sorted(Comparator.comparing(Post::postedAt).reversed()).limit(3).toList()))
                .sorted(Comparator.comparingInt(Listed::version).reversed())
                .toList();
    }

    /** 그 버전의 안내를 읽는다 (여럿이면 읽히는 것이 나올 때까지 나중 것부터). 읽은 것은 기억해 둔다 */
    private GameVersion update(Listed notice) {
        for (Post post : notice.posts()) {
            String content = content(post.id());
            GameVersion version = content == null ? null : reader.read(post.subject(), content, post.postedAt());
            if (version != null && version.number() == notice.version()) {
                read.put(post.id(), version);
                return version;
            }
        }
        return null;
    }

    private Instant previewStart(Listed notice) {
        for (Post post : notice.posts()) {
            String content = content(post.id());
            Instant start = content == null ? null : reader.previewStart(content);
            if (start != null) {
                return start;
            }
        }
        return null;
    }

    /** 글 하나의 본문(HTML). 받지 못하면 null */
    private String content(String postId) {
        URI uri = UriComponentsBuilder.fromUriString(base() + "/community/post/wapi/getPostFull").queryParam("post_id", postId).build().toUri();
        JsonNode body = get(uri);
        if (body == null || body.path("retcode").asInt(-1) != 0) {
            return null;
        }
        JsonNode post = body.path("data").path("post").path("post");
        if (!post.path("content").isString()) {
            return null;
        }
        String content = post.path("content").asString("");
        // 오래된 글은 content에 언어 이름("ko-kr")만 있고 글은 structured_content(Quill delta JSON)에 있다
        return content.length() >= MIN_CONTENT ? content : deltaText(post.path("structured_content").asString(""), content);
    }

    /** structured_content에서 글자만 (그림 등은 뺀다). 못 읽으면 fallback */
    private static String deltaText(String json, String fallback) {
        if (json.isBlank() || json.length() > MAX_BODY) {
            return fallback;
        }
        try {
            StringBuilder out = new StringBuilder();
            for (JsonNode op : JsonMapper.shared().readTree(json)) {
                if (op.path("insert").isString()) {
                    // 이 글은 뒤에서 HTML처럼 읽힌다: 글자 그대로의 <…>가 꼬리표로 지워지지 않게 바꿔 둔다
                    out.append(HtmlUtils.htmlEscape(op.path("insert").asString("")));
                }
            }
            return out.isEmpty() ? fallback : out.toString();
        } catch (JacksonException e) {
            return fallback;
        }
    }

    private String base() {
        String value = properties.hoyolabUrl() == null ? "" : properties.hoyolabUrl().strip();
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    private JsonNode get(URI uri) {
        try {
            // JSON은 UTF-8이다 (charset을 빼고 보내도 글자가 깨지지 않게 바이트로 받는다)
            byte[] body = restClient.get().uri(uri).header("x-rpc-language", "ko-kr").retrieve().body(byte[].class);
            return body == null || body.length > MAX_BODY ? null : JsonMapper.shared().readTree(body);
        } catch (RestClientException | JacksonException | IllegalArgumentException e) {
            log.debug("{} hoyolab notice unavailable: {}", game, e.getClass().getSimpleName());
            return null;
        }
    }
}
