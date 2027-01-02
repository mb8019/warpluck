package io.github.mb8019.warpluck.broadcast;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 유튜브 채널의 "게시물" 탭 (키 필요 없음). 최근 글 열 개쯤의 번호·글·올라온 때를 읽는다.
 * 실버 팰리스 보상 소식과 트릭컬 쿠폰이 같이 쓴다. 유튜브가 확인을 요구하거나 너무 자주 묻는다고 하면 PAUSE만큼 쉰다
 */
public final class YoutubePosts {

    /** 쉬는 시간 */
    public static final Duration PAUSE = Duration.ofHours(6);
    private static final Logger log = LoggerFactory.getLogger(YoutubePosts.class);
    private static final int PAGE_MAX = 4 * 1024 * 1024;
    private static final String DATA = "var ytInitialData = ";
    private static final String DATA_END = ";</script>";
    private static final Pattern POST_ID = Pattern.compile("Ug[A-Za-z0-9_-]{6,38}");
    private static final Pattern AGO = Pattern.compile("(\\d{1,3})\\s+(second|minute|hour|day|week|month|year)s?\\s+ago");

    /**
     * 글 하나
     *
     * @param postedAt 올라온 때의 어림 ("4 days ago"뿐이라 정확하지 않다). 읽지 못하면 null
     */
    public record Post(String id, String text, Instant postedAt) {

        public String url() {
            return "https://www.youtube.com/post/" + id;
        }
    }

    private final RestClient restClient;
    private final BroadcastProperties youtube;
    private final String channel;
    private final String label;
    private volatile Instant pausedUntil;

    /**
     * @param channel 채널 번호 (UC…)
     * @param label   로그에 적는 이름
     */
    public YoutubePosts(RestClient restClient, BroadcastProperties youtube, String channel, String label) {
        this.restClient = restClient;
        this.youtube = youtube;
        this.channel = channel == null ? "" : channel.strip();
        this.label = label;
    }

    public boolean paused(Instant now) {
        return pausedUntil != null && now.isBefore(pausedUntil);
    }

    /** 게시물 탭의 글 (새 글부터). 받지 못하면 null */
    public List<Post> fetch(Instant now) {
        String base = youtube.youtubeUrl() == null ? "" : youtube.youtubeUrl().strip().replaceAll("/+$", "");
        if (!base.matches("https?://[^\\s?#]+") || !channel.matches("UC[A-Za-z0-9_-]{22}")) {
            return null;
        }
        try {
            // 올라온 때를 읽으려고 영어 화면으로 받는다 (글은 쓴 그대로 온다)
            String html = restClient.get().uri(URI.create(base + "/channel/" + channel + "/posts?hl=en&gl=US"))
                    .header("Accept-Language", "en")
                    .exchange((request, response) -> body(response, now));
            return read(html, channel, now);
        } catch (RestClientException | IllegalArgumentException e) {
            log.debug("{}: youtube posts unavailable: {}", label, e.getClass().getSimpleName());
            return null;
        }
    }

    private String body(org.springframework.http.client.ClientHttpResponse response, Instant now) throws IOException {
        int status = response.getStatusCode().value();
        if (response.getStatusCode().is3xxRedirection() || status == 429) {
            pausedUntil = now.plus(PAUSE);
            log.info("{}: youtube asked to verify ({}), waiting {}h", label, status, PAUSE.toHours());
            return null;
        }
        if (!response.getStatusCode().is2xxSuccessful()) {
            return null;
        }
        try (var in = response.getBody()) {
            return new String(in.readNBytes(PAGE_MAX), StandardCharsets.UTF_8);
        }
    }

    /**
     * 게시물 탭 페이지의 글 (페이지 순서 = 새 글부터)
     *
     * @param channel 이 채널이 쓴 글만 본다 (다른 채널의 글을 공유한 것은 뺀다)
     * @return 게시물을 하나도 찾지 못했으면(확인 페이지, 모양이 바뀜) null
     */
    public static List<Post> read(String html, String channel, Instant now) {
        int start = html == null ? -1 : html.indexOf(DATA);
        int end = start < 0 ? -1 : html.indexOf(DATA_END, start);
        if (end < 0) {
            return null;
        }
        List<JsonNode> posts;
        try {
            posts = JsonMapper.shared().readTree(html.substring(start + DATA.length(), end)).findValues("backstagePostRenderer");
        } catch (JacksonException e) {
            return null;
        }
        if (posts.isEmpty()) {
            return null;
        }
        Map<String, Post> out = new LinkedHashMap<>();
        for (JsonNode post : posts) {
            String id = post.path("postId").asString("");
            String author = post.path("authorEndpoint").path("browseEndpoint").path("browseId").asString("");
            if (POST_ID.matcher(id).matches() && (author.isEmpty() || author.equals(channel))) {
                out.putIfAbsent(id, new Post(id, text(post.path("contentText")), ago(text(post.path("publishedTimeText")), now)));
            }
        }
        return new ArrayList<>(out.values());
    }

    private static String text(JsonNode node) {
        StringBuilder out = new StringBuilder(node.path("simpleText").asString(""));
        node.path("runs").forEach(run -> out.append(run.path("text").asString("")));
        return out.toString();
    }

    /** "1 day ago (edited)" → 어림한 때. 읽지 못하면 null */
    public static Instant ago(String text, Instant now) {
        Matcher matcher = AGO.matcher(text);
        if (!matcher.find()) {
            return null;
        }
        long count = Long.parseLong(matcher.group(1));
        return now.minus(switch (matcher.group(2)) {
            case "second" -> Duration.ofSeconds(count);
            case "minute" -> Duration.ofMinutes(count);
            case "hour" -> Duration.ofHours(count);
            case "day" -> Duration.ofDays(count);
            case "week" -> Duration.ofDays(count * 7);
            case "month" -> Duration.ofDays(count * 30);
            default -> Duration.ofDays(count * 365);
        });
    }
}
