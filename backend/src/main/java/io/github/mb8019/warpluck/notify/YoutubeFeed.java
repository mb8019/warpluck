package io.github.mb8019.warpluck.notify;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 유튜브 채널의 새 영상 목록 (최근 15개).
 * <ul>
 * <li>API 키를 넣었으면 공식 YouTube Data API v3(채널의 업로드 재생목록)로 받는다. 쇼츠는 채널의 쇼츠 재생목록(UUSH…)으로 가린다
 * <li>키가 없거나 API가 실패하면 공개 RSS(키 필요 없음)로 받는다. RSS는 잠깐씩, 때로는 몇 시간씩 404·500을 주므로 몇 번 다시 묻는다
 * </ul>
 */
@Component
public class YoutubeFeed {

    private static final Logger log = LoggerFactory.getLogger(YoutubeFeed.class);
    private static final Pattern CHANNEL_ID = Pattern.compile("UC[A-Za-z0-9_-]{22}");
    /** API 오류 이유 (quotaExceeded 등). 로그에는 이 모양만 남긴다 */
    private static final Pattern REASON = Pattern.compile("[A-Za-z_]{1,40}");
    /** 한 번에 받는 영상 수 (RSS와 같다) */
    static final int API_RESULTS = 15;
    /** 쇼츠를 가릴 때 보는 최근 쇼츠 수 */
    static final int API_SHORTS = 50;
    private static final String ATOM = "http://www.w3.org/2005/Atom";
    private static final String YT = "http://www.youtube.com/xml/schemas/2015";
    private static final String MEDIA = "http://search.yahoo.com/mrss/";
    private static final Pattern VIDEO_ID = Pattern.compile("[A-Za-z0-9_-]{11}");
    static final int MAX_TITLE = 200;
    static final int MAX_DESCRIPTION = 2000;
    static final int ATTEMPTS = 3;
    /** 다시 묻기 전에 기다리는 시간 */
    static final Duration RETRY_PAUSE = Duration.ofSeconds(3);

    /**
     * 영상 하나
     *
     * @param shorts      쇼츠인지 (같은 영상을 일반 영상과 쇼츠로 같이 올리기도 한다)
     * @param description 영상 설명 (림버스 인격 영상은 첫 줄에 "2026.10.29 (KST) 신규 인격 특정 추출"처럼 날짜가 있다)
     */
    public record Video(String id, String title, Instant published, boolean shorts, String description) {

        public String url() {
            return shorts ? "https://www.youtube.com/shorts/" + id : "https://www.youtube.com/watch?v=" + id;
        }

        /** 유튜브 썸네일 (영상 번호는 확인한 값이라 그대로 넣는다) */
        public String thumbnail() {
            return "https://i.ytimg.com/vi/" + id + "/hqdefault.jpg";
        }
    }

    private final RestClient restClient;
    private final YoutubeNotifyProperties properties;
    private final Duration retryPause;
    /** 마지막으로 로그에 남긴 API 문제 (같은 문제를 10분마다 다시 남기지 않는다). 문제가 없으면 null */
    private volatile String apiProblem;

    @Autowired
    public YoutubeFeed(RestClient youtubeRestClient, YoutubeNotifyProperties properties) {
        this(youtubeRestClient, properties, RETRY_PAUSE);
    }

    YoutubeFeed(RestClient restClient, YoutubeNotifyProperties properties, Duration retryPause) {
        this.restClient = restClient;
        this.properties = properties;
        this.retryPause = retryPause;
    }

    /** 공식 API로 받는지 (API 키를 넣었는지) */
    public boolean usesApi() {
        return properties.key() != null;
    }

    /** 최근 영상 (최신 먼저). API와 RSS 모두 받지 못하면 비어 있다 (빈 목록과 다르다) */
    public Optional<List<Video>> videos(String channelId) {
        if (usesApi() && channelId != null && CHANNEL_ID.matcher(channelId).matches()) {
            Optional<List<Video>> videos = api(channelId);
            if (videos.isPresent()) {
                return videos;
            }
        }
        return rss(channelId);
    }

    /**
     * 공식 API: 채널의 업로드 재생목록(UU…)의 최근 영상. 비공개·삭제된 영상은 뺀다.
     * 키는 주소가 아니라 머리글(X-Goog-Api-Key)로 보내서 오류 메시지·로그에 주소가 찍혀도 키는 나오지 않는다
     */
    private Optional<List<Video>> api(String channelId) {
        String suffix = channelId.substring(2);
        for (int attempt = 1; attempt <= ATTEMPTS; attempt++) {
            if (attempt > 1 && !DiscordWebhook.pause(retryPause)) {
                return Optional.empty();
            }
            try {
                byte[] body = playlist("UU" + suffix, API_RESULTS);
                if (body != null) {
                    List<Video> videos = parseApi(body, shorts("UUSH" + suffix));
                    if (apiProblem != null) {
                        log.info("youtube api available again");
                        apiProblem = null;
                    }
                    return Optional.of(videos);
                }
            } catch (RestClientResponseException e) {
                // 키가 틀렸거나 하루 할당량을 다 썼으면 다시 물어도 같다: RSS로 넘어간다
                if (e.getStatusCode().is4xxClientError()) {
                    problem(e.getStatusCode().value() + " " + reason(e.getResponseBodyAsByteArray()));
                    return Optional.empty();
                }
                problem(String.valueOf(e.getStatusCode().value()));
            } catch (RestClientException | IllegalArgumentException | JacksonException e) {
                problem(e.getClass().getSimpleName());
            }
        }
        return Optional.empty();
    }

    private byte[] playlist(String playlistId, int results) {
        URI uri = UriComponentsBuilder.fromUriString(properties.apiUrl().strip().replaceAll("/+$", "") + "/playlistItems")
                .queryParam("part", "snippet,contentDetails")
                .queryParam("maxResults", results)
                .queryParam("playlistId", playlistId)
                .build()
                .toUri();
        return restClient.get().uri(uri).header("X-Goog-Api-Key", properties.key()).retrieve().body(byte[].class);
    }

    /** 채널의 최근 쇼츠 번호 (쇼츠 재생목록 UUSH…). 받지 못하면(쇼츠가 없는 채널 등) 비어 있다: 그러면 모두 일반 영상으로 본다 */
    private Set<String> shorts(String playlistId) {
        try {
            byte[] body = playlist(playlistId, API_SHORTS);
            return body == null ? Set.of() : Set.copyOf(parseApi(body, Set.of()).stream().map(Video::id).toList());
        } catch (RestClientException | IllegalArgumentException | JacksonException e) {
            return Set.of();
        }
    }

    /** 같은 문제는 한 번만 남긴다 (키는 남기지 않는다) */
    private void problem(String problem) {
        if (!problem.equals(apiProblem)) {
            apiProblem = problem;
            log.warn("youtube api unavailable ({}), using the rss feed", problem);
        }
    }

    /** 오류 응답의 이유 (예: quotaExceeded, API_KEY_INVALID). 모양이 이상하면 "unknown" */
    static String reason(byte[] body) {
        try {
            JsonNode error = JsonMapper.shared().readTree(body).path("error");
            for (JsonNode detail : error.path("details")) {
                String reason = detail.path("reason").asString("");
                if (REASON.matcher(reason).matches()) {
                    return reason;
                }
            }
            String reason = error.path("errors").path(0).path("reason").asString("");
            return REASON.matcher(reason).matches() ? reason : "unknown";
        } catch (JacksonException | IllegalArgumentException e) {
            return "unknown";
        }
    }

    /**
     * API 응답(playlistItems)에서 영상을 읽는다 (최신 먼저). 비공개·삭제된 영상(올린 때가 없다)과 깨진 줄은 뺀다.
     * JSON이 아니거나 items가 없으면 IllegalArgumentException
     */
    static List<Video> parseApi(byte[] json, Set<String> shorts) {
        JsonNode items;
        try {
            items = JsonMapper.shared().readTree(json).path("items");
        } catch (JacksonException e) {
            throw new IllegalArgumentException("not a playlist", e);
        }
        if (!items.isArray()) {
            throw new IllegalArgumentException("not a playlist");
        }
        List<Video> videos = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (JsonNode item : items) {
            JsonNode snippet = item.path("snippet");
            String id = string(item.path("contentDetails").path("videoId"));
            if (id.isEmpty()) {
                id = string(snippet.path("resourceId").path("videoId"));
            }
            Instant published = instant(string(item.path("contentDetails").path("videoPublishedAt")));
            if (!VIDEO_ID.matcher(id).matches() || published == null || !seen.add(id)) {
                continue;
            }
            String title = string(snippet.path("title")).replaceAll("\\s+", " ").strip();
            if (title.isEmpty()) {
                continue;
            }
            if (title.length() > MAX_TITLE) {
                title = title.substring(0, MAX_TITLE) + "…";
            }
            videos.add(new Video(id, title, published, shorts.contains(id), description(string(snippet.path("description")))));
        }
        videos.sort(Comparator.comparing(Video::published).reversed());
        return List.copyOf(videos);
    }

    /** 글이면 그 글, 아니면(없거나 숫자·객체) 빈 글 */
    private static String string(JsonNode node) {
        return node.isString() ? node.asString() : "";
    }

    /** 공개 RSS: 몇 번 물어도 받지 못하면 비어 있다 */
    private Optional<List<Video>> rss(String channelId) {
        URI uri = UriComponentsBuilder.fromUriString(properties.feedUrl().strip())
                .queryParam("channel_id", channelId)
                .build()
                .toUri();
        for (int attempt = 1; attempt <= ATTEMPTS; attempt++) {
            if (attempt > 1 && !DiscordWebhook.pause(retryPause)) {
                return Optional.empty();
            }
            try {
                byte[] body = restClient.get().uri(uri).retrieve().body(byte[].class);
                if (body != null) {
                    return Optional.of(parse(body));
                }
            } catch (RestClientException | IllegalArgumentException e) {
                // 잠깐 404·500을 주거나 엉뚱한 글을 주는 일이 있다: 다시 묻는다
            }
        }
        return Optional.empty();
    }

    /** RSS(Atom) 글에서 영상을 읽는다. 깨진 줄은 뺀다. XML이 아니거나 DOCTYPE이 있으면 IllegalArgumentException */
    static List<Video> parse(byte[] xml) {
        Document document;
        try {
            document = builder().parse(new ByteArrayInputStream(xml));
        } catch (SAXException | IOException e) {
            throw new IllegalArgumentException("not a feed", e);
        }
        Element feed = document.getDocumentElement();
        if (feed == null || !ATOM.equals(feed.getNamespaceURI()) || !"feed".equals(feed.getLocalName())) {
            throw new IllegalArgumentException("not a feed");
        }
        List<Video> videos = new ArrayList<>();
        NodeList entries = feed.getElementsByTagNameNS(ATOM, "entry");
        for (int i = 0; i < entries.getLength(); i++) {
            Element entry = (Element) entries.item(i);
            String id = text(entry, YT, "videoId");
            if (id == null || !VIDEO_ID.matcher(id).matches()) {
                continue;
            }
            String title = text(entry, ATOM, "title");
            title = title == null ? "" : title.replaceAll("\\s+", " ").strip();
            if (title.length() > MAX_TITLE) {
                title = title.substring(0, MAX_TITLE) + "…";
            }
            videos.add(new Video(id, title, instant(text(entry, ATOM, "published")), shorts(entry), description(entry)));
        }
        return List.copyOf(videos);
    }

    /** 바깥 문서·엔티티를 읽지 않는 파서 (XXE·엔티티 폭탄 막기) */
    private static DocumentBuilder builder() {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            DocumentBuilder builder = factory.newDocumentBuilder();
            // 기본 처리기는 깨진 글을 표준 오류에 찍는다: 조용히 예외만 던진다
            builder.setErrorHandler(new DefaultHandler());
            return builder;
        } catch (ParserConfigurationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** media:group 안의 영상 설명 (줄바꿈은 그대로, 너무 길면 자른다) */
    private static String description(Element entry) {
        for (Node child = entry.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element group && MEDIA.equals(group.getNamespaceURI()) && "group".equals(group.getLocalName())) {
                String text = text(group, MEDIA, "description");
                if (text != null) {
                    return description(text);
                }
            }
        }
        return "";
    }

    /** 영상 설명: 줄바꿈은 \n으로 맞추고, 너무 길면 자른다 */
    private static String description(String text) {
        String normalized = text.replace("\r\n", "\n").replace('\r', '\n');
        return normalized.length() > MAX_DESCRIPTION ? normalized.substring(0, MAX_DESCRIPTION) : normalized;
    }

    /** 바로 아래 자식의 글 (entry 안의 media:group 등 더 깊은 곳은 보지 않는다) */
    private static String text(Element parent, String namespace, String name) {
        for (Node child = parent.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element element && namespace.equals(element.getNamespaceURI()) && name.equals(element.getLocalName())) {
                return element.getTextContent().strip();
            }
        }
        return null;
    }

    private static boolean shorts(Element entry) {
        for (Node child = entry.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element link && ATOM.equals(link.getNamespaceURI()) && "link".equals(link.getLocalName())
                    && link.getAttribute("href").contains("/shorts/")) {
                return true;
            }
        }
        return false;
    }

    private static Instant instant(String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(text).toInstant();
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
