package io.github.mb8019.warpluck.notify;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

/**
 * 유튜브 채널의 새 영상 목록 (공개 RSS, 키 필요 없음. 최근 15개).
 * 유튜브의 이 주소는 가끔 잠깐씩 404·500을 주므로 한 번 확인할 때 몇 번 다시 묻는다.
 */
@Component
public class YoutubeFeed {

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

    @Autowired
    public YoutubeFeed(RestClient youtubeRestClient, YoutubeNotifyProperties properties) {
        this(youtubeRestClient, properties, RETRY_PAUSE);
    }

    YoutubeFeed(RestClient restClient, YoutubeNotifyProperties properties, Duration retryPause) {
        this.restClient = restClient;
        this.properties = properties;
        this.retryPause = retryPause;
    }

    /** 최근 영상 (최신 먼저). 몇 번 물어도 받지 못하면 비어 있다 (빈 목록과 다르다) */
    public Optional<List<Video>> videos(String channelId) {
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
                    String normalized = text.replace("\r\n", "\n").replace('\r', '\n');
                    return normalized.length() > MAX_DESCRIPTION ? normalized.substring(0, MAX_DESCRIPTION) : normalized;
                }
            }
        }
        return "";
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
        if (text == null) {
            return null;
        }
        try {
            return OffsetDateTime.parse(text).toInstant();
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
