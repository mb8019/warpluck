package io.github.mb8019.warpluck.notify;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.RequestMatcher;
import org.springframework.web.client.RestClient;

@ExtendWith(OutputCaptureExtension.class)
class YoutubeFeedTest {

    private static final String CHANNEL = "UCpqyr6h4RCXCEswHlkSjykA";
    private static final String UPLOADS = "UUpqyr6h4RCXCEswHlkSjykA";
    private static final String SHORTS = "UUSHpqyr6h4RCXCEswHlkSjykA";
    /** 테스트용 가짜 키. 주소·로그에 나오면 안 된다 */
    private static final String KEY = "AIzaTEST-secret-key_123";
    private static final String FEED = "https://youtube.test/feeds/videos.xml?channel_id=" + CHANNEL;

    private MockRestServiceServer server;
    private RestClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = builder.build();
    }

    private YoutubeFeed feed(String key) {
        return new YoutubeFeed(client, new YoutubeNotifyProperties(true, CHANNEL, "limbus", null, "https://youtube.test/feeds/videos.xml",
                Duration.ofDays(3), Duration.ofSeconds(1), key, "https://api.test/youtube/v3/"), Duration.ZERO);
    }

    /** 키는 머리글로만 보내고 주소에는 넣지 않는다 */
    private static RequestMatcher keyOnlyInHeader() {
        return request -> assertThat(request.getURI().toString()).doesNotContain(KEY).doesNotContain("key=");
    }

    private void expectPlaylist(String playlist, String json) {
        server.expect(requestTo(org.hamcrest.Matchers.startsWith("https://api.test/youtube/v3/playlistItems?")))
                .andExpect(queryParam("playlistId", playlist))
                .andExpect(queryParam("part", "snippet,contentDetails"))
                .andExpect(header("X-Goog-Api-Key", KEY))
                .andExpect(keyOnlyInHeader())
                .andRespond(withSuccess(json, MediaType.APPLICATION_JSON));
    }

    /** playlistItems 응답의 한 줄 (실제 API와 같은 모양) */
    private static String item(String id, String title, String published, String description) {
        String details = published == null ? "{\"videoId\":\"%s\"}".formatted(id) : "{\"videoId\":\"%s\",\"videoPublishedAt\":\"%s\"}".formatted(id, published);
        return """
                {"kind":"youtube#playlistItem","id":"UExx%1$s","snippet":{"publishedAt":"2026-10-29T09:00:01Z","channelId":"%5$s",
                "title":"%2$s","description":"%3$s","thumbnails":{},"channelTitle":"ProjectMoon Official","playlistId":"UU",
                "position":0,"resourceId":{"kind":"youtube#video","videoId":"%1$s"}},"contentDetails":%4$s}"""
                .formatted(id, title, description, details, CHANNEL);
    }

    private static String playlist(String... items) {
        return "{\"kind\":\"youtube#playlistItemListResponse\",\"etag\":\"x\",\"items\":[" + String.join(",", items)
                + "],\"pageInfo\":{\"totalResults\":" + items.length + ",\"resultsPerPage\":15}}";
    }

    private static String rss(String id, String title) {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <feed xmlns:yt="http://www.youtube.com/xml/schemas/2015" xmlns:media="http://search.yahoo.com/mrss/" xmlns="http://www.w3.org/2005/Atom">
                 <entry>
                  <yt:videoId>%s</yt:videoId>
                  <title>%s</title>
                  <link rel="alternate" href="https://www.youtube.com/watch?v=%1$s"/>
                  <published>2026-10-28T09:00:00+00:00</published>
                  <media:group><media:description>from rss</media:description></media:group>
                 </entry>
                </feed>
                """.formatted(id, title);
    }

    private static String error(int code, String reason, String status) {
        return """
                {"error":{"code":%d,"message":"no","errors":[{"message":"no","domain":"youtube.quota","reason":"%s"}],"status":"%s"}}"""
                .formatted(code, reason, status);
    }

    @Test
    void readsTheUploadsPlaylistWithTheKeyInAHeader() {
        expectPlaylist(UPLOADS, playlist(
                item("aaaaaaaaaaa", "LimbusCompany   [000] 새 인격", "2026-10-29T09:00:00Z", "2026.10.29 (KST) 신규 인격 특정 추출\\r\\n[000] 새 인격"),
                item("sssssssssss", "LimbusCompany [000] 새 인격", "2026-10-29T09:00:05Z", ""),
                // 비공개·삭제된 영상은 올린 때가 없다
                item("ppppppppppp", "Private video", null, ""),
                item("ddddddddddd", "Deleted video", null, ""),
                item("bbbbbbbbbbb", "[ Limbus Company - OST ] Chapter 10", "2026-10-24T09:00:00Z", "OST"),
                // 같은 영상이 두 번 오면 한 번만
                item("bbbbbbbbbbb", "[ Limbus Company - OST ] Chapter 10", "2026-10-24T09:00:00Z", "OST")));
        expectPlaylist(SHORTS, playlist(item("sssssssssss", "LimbusCompany [000] 새 인격", "2026-10-29T09:00:05Z", "")));

        Optional<List<YoutubeFeed.Video>> videos = feed(KEY).videos(CHANNEL);

        server.verify();
        assertThat(videos).hasValueSatisfying(list -> assertThat(list).containsExactly(
                new YoutubeFeed.Video("sssssssssss", "LimbusCompany [000] 새 인격", Instant.parse("2026-10-29T09:00:05Z"), true, ""),
                new YoutubeFeed.Video("aaaaaaaaaaa", "LimbusCompany [000] 새 인격", Instant.parse("2026-10-29T09:00:00Z"), false,
                        "2026.10.29 (KST) 신규 인격 특정 추출\n[000] 새 인격"),
                new YoutubeFeed.Video("bbbbbbbbbbb", "[ Limbus Company - OST ] Chapter 10", Instant.parse("2026-10-24T09:00:00Z"), false, "OST")));
        assertThat(videos.get().get(0).url()).isEqualTo("https://www.youtube.com/shorts/sssssssssss");
        assertThat(feed(KEY).usesApi()).isTrue();
    }

    @Test
    void treatsEverythingAsAVideoWhenTheShortsListIsUnavailable() {
        expectPlaylist(UPLOADS, playlist(item("aaaaaaaaaaa", "Limbus PV", "2026-10-29T09:00:00Z", "")));
        server.expect(requestTo(org.hamcrest.Matchers.startsWith("https://api.test/youtube/v3/playlistItems?")))
                .andExpect(queryParam("playlistId", SHORTS))
                .andRespond(withResourceNotFound().body(error(404, "playlistNotFound", "NOT_FOUND")).contentType(MediaType.APPLICATION_JSON));

        assertThat(feed(KEY).videos(CHANNEL)).hasValueSatisfying(list -> assertThat(list).singleElement()
                .satisfies(video -> assertThat(video.shorts()).isFalse()));
        server.verify();
    }

    @Test
    void usesTheFeedWhenTheApiRefusesTheKeyAndSaysSoOnce(CapturedOutput output) {
        YoutubeFeed feed = feed(KEY);
        for (int i = 0; i < 2; i++) {
            server.expect(requestTo(org.hamcrest.Matchers.startsWith("https://api.test/youtube/v3/playlistItems?")))
                    .andExpect(keyOnlyInHeader())
                    .andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON).body("""
                            {"error":{"code":400,"message":"API key not valid. Please pass a valid API key.","errors":[{"message":"API key not valid.",
                            "domain":"global","reason":"badRequest"}],"status":"INVALID_ARGUMENT","details":[{"@type":"type.googleapis.com/google.rpc.ErrorInfo",
                            "reason":"API_KEY_INVALID","domain":"googleapis.com"}]}}"""));
            // 키가 틀리면 다시 묻지 않고 바로 RSS로
            server.expect(requestTo(FEED)).andExpect(headerDoesNotExist("X-Goog-Api-Key"))
                    .andRespond(withSuccess(rss("rrrrrrrrrrr", "Limbus from rss"), MediaType.APPLICATION_XML));
        }

        for (int i = 0; i < 2; i++) {
            assertThat(feed.videos(CHANNEL)).hasValueSatisfying(list -> assertThat(list).extracting(YoutubeFeed.Video::id).containsExactly("rrrrrrrrrrr"));
        }

        server.verify();
        assertThat(output.getAll().split("youtube api unavailable \\(400 API_KEY_INVALID\\), using the rss feed", -1)).hasSize(2);
        assertThat(output.getAll()).doesNotContain(KEY).doesNotContain("AIza");
    }

    @Test
    void usesTheFeedWhenTheDailyQuotaIsUsedUp(CapturedOutput output) {
        server.expect(requestTo(org.hamcrest.Matchers.startsWith("https://api.test/youtube/v3/playlistItems?")))
                .andRespond(withStatus(HttpStatus.FORBIDDEN).contentType(MediaType.APPLICATION_JSON).body(error(403, "quotaExceeded", "PERMISSION_DENIED")));
        server.expect(requestTo(FEED)).andRespond(withSuccess(rss("rrrrrrrrrrr", "Limbus from rss"), MediaType.APPLICATION_XML));

        assertThat(feed(KEY).videos(CHANNEL)).isPresent();
        server.verify();
        assertThat(output.getAll()).contains("youtube api unavailable (403 quotaExceeded), using the rss feed");
    }

    @Test
    void retriesTheApiOnServerErrorsThenSaysWhenItWorksAgain(CapturedOutput output) {
        YoutubeFeed feed = feed(KEY);
        server.expect(ExpectedCount.times(YoutubeFeed.ATTEMPTS), requestTo(org.hamcrest.Matchers.startsWith("https://api.test/youtube/v3/playlistItems?")))
                .andRespond(withServerError());
        server.expect(ExpectedCount.times(YoutubeFeed.ATTEMPTS), requestTo(FEED)).andRespond(withServerError());

        // 둘 다 안 되면 비어 있다 (빈 목록과 다르다)
        assertThat(feed.videos(CHANNEL)).isEmpty();
        server.verify();
        server.reset();

        expectPlaylist(UPLOADS, playlist(item("aaaaaaaaaaa", "Limbus PV", "2026-10-29T09:00:00Z", "")));
        expectPlaylist(SHORTS, playlist());
        assertThat(feed.videos(CHANNEL)).hasValueSatisfying(list -> assertThat(list).hasSize(1));
        server.verify();
        assertThat(output.getAll()).contains("youtube api unavailable (500), using the rss feed").contains("youtube api available again");
    }

    @Test
    void usesOnlyTheFeedWithoutAKey() {
        for (String key : new String[] {null, "", "   "}) {
            server.expect(requestTo(FEED)).andExpect(headerDoesNotExist("X-Goog-Api-Key"))
                    .andRespond(withSuccess(rss("rrrrrrrrrrr", "Limbus from rss"), MediaType.APPLICATION_XML));
            assertThat(feed(key).usesApi()).isFalse();
            assertThat(feed(key).videos(CHANNEL)).isPresent();
            server.verify();
            server.reset();
        }
    }

    @Test
    void skipsOddLinesAndRejectsWhatIsNotAPlaylist() {
        String odd = playlist(
                "{\"snippet\":{\"title\":\"no id\"},\"contentDetails\":{\"videoPublishedAt\":\"2026-10-29T09:00:00Z\"}}",
                "{\"snippet\":{\"title\":{\"x\":1}},\"contentDetails\":{\"videoId\":\"ccccccccccc\",\"videoPublishedAt\":\"2026-10-29T09:00:00Z\"}}",
                "{\"snippet\":{\"title\":\"number id\"},\"contentDetails\":{\"videoId\":12345678901,\"videoPublishedAt\":\"2026-10-29T09:00:00Z\"}}",
                "{\"snippet\":{\"title\":\"bad time\"},\"contentDetails\":{\"videoId\":\"eeeeeeeeeee\",\"videoPublishedAt\":\"yesterday\"}}",
                "{\"snippet\":{\"title\":\"bad id\"},\"contentDetails\":{\"videoId\":\"<script>xx</script>\",\"videoPublishedAt\":\"2026-10-29T09:00:00Z\"}}",
                "\"just text\"",
                item("fffffffffff", "x".repeat(300), "2026-10-29T09:00:00Z", "d".repeat(3000)));

        List<YoutubeFeed.Video> videos = YoutubeFeed.parseApi(odd.getBytes(StandardCharsets.UTF_8), Set.of());

        assertThat(videos).singleElement().satisfies(video -> {
            assertThat(video.id()).isEqualTo("fffffffffff");
            assertThat(video.title()).hasSize(YoutubeFeed.MAX_TITLE + 1).endsWith("…");
            assertThat(video.description()).hasSize(YoutubeFeed.MAX_DESCRIPTION);
        });
        assertThatThrownBy(() -> YoutubeFeed.parseApi("<html>".getBytes(StandardCharsets.UTF_8), Set.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> YoutubeFeed.parseApi("{\"items\":{}}".getBytes(StandardCharsets.UTF_8), Set.of())).isInstanceOf(IllegalArgumentException.class);
        assertThat(YoutubeFeed.reason("not json".getBytes(StandardCharsets.UTF_8))).isEqualTo("unknown");
        assertThat(YoutubeFeed.reason(error(403, "quota exceeded; AIzaSECRET", "X").getBytes(StandardCharsets.UTF_8))).isEqualTo("unknown");
    }

    @Test
    void neverPrintsTheKeyWithTheSettings() {
        YoutubeNotifyProperties properties = new YoutubeNotifyProperties(true, CHANNEL, "limbus", null, "https://youtube.test/feeds/videos.xml",
                Duration.ofDays(3), Duration.ofSeconds(1), KEY, "https://api.test/youtube/v3");
        assertThat(properties.toString()).doesNotContain(KEY).contains("apiKey=set");
        assertThat(properties.key()).isEqualTo(KEY);
    }
}
