package io.github.mb8019.warpluck.broadcast;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.web.client.RestClient;

import io.github.mb8019.warpluck.notify.BroadcastNotifier;
import io.github.mb8019.warpluck.notify.YoutubeFeed;

class BroadcastServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-02T06:00:00Z");
    private static final String WUWA_CHANNEL = "UCKuq0c-RXYaulECSuu5hFug";
    /** 이 답이면 302 (유튜브 확인 페이지로 돌려보내기) */
    private static final String SORRY = "@302";
    private static final Map<String, String> CHANNELS = Map.of("genshin", "UCcum1rCJ5GJeQ_xv0xrohqg", "starrail", "UCH33CJMcI0XZUpIhWRHiUuw",
            "zzz", "UCmry1hfaRHI_iTfxUMhC8mA", "wuwa", WUWA_CHANNEL, "bluearchive-kr", "UCj0iColXMAjPA92rH-AXVGQ",
            "bluearchive-jp", "UCmgf8DJrAXFnU7j3u0kklUQ");

    /** 받은 요청 (주소, x-rpc-language) */
    private final List<String> requests = new ArrayList<>();
    private final Map<String, String> languages = new HashMap<>();
    /** 경로+쿼리 → 답 (null이면 500) */
    private Function<String, String> responder;
    private final BroadcastNotifier notifier = mock(BroadcastNotifier.class);
    private Instant now = NOW;
    private final Clock clock = new Clock() {
        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    };

    private RestClient client;

    @BeforeEach
    void setUp() {
        responder = BroadcastServiceTest::realResponses;
        client = RestClient.builder().requestFactory((URI uri, org.springframework.http.HttpMethod method) -> {
            MockClientHttpRequest request = new MockClientHttpRequest(method, uri) {
                @Override
                protected org.springframework.http.client.ClientHttpResponse executeInternal() {
                    String key = uri.getHost() + uri.getRawPath() + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery());
                    requests.add(key);
                    languages.put(key, getHeaders().getFirst("x-rpc-language"));
                    String body = responder.apply(key);
                    if (SORRY.equals(body)) {
                        return new MockClientHttpResponse(new byte[0], HttpStatus.FOUND);
                    }
                    return body == null ? new MockClientHttpResponse(new byte[0], HttpStatus.INTERNAL_SERVER_ERROR)
                            : new MockClientHttpResponse(body.getBytes(StandardCharsets.UTF_8), HttpStatus.OK);
                }
            };
            return request;
        }).build();
    }

    /** 2026-11-02에 받은 실제 응답 (줄인 것). 본문을 저장해 두지 않은 공지는 500 */
    private static String realResponses(String key) {
        Map<String, String> games = Map.of("2", "genshin", "6", "starrail", "8", "zzz");
        if (key.startsWith("hoyolab.test/community/post/wapi/getNewsList?gids=")) {
            String gid = key.substring(key.indexOf("gids=") + 5, key.indexOf('&'));
            return Fixtures.text("hoyolab-" + games.get(gid) + (key.contains("last_id=50") ? "-2.json" : "-1.json"));
        }
        if (key.startsWith("hoyolab.test/community/post/wapi/getPostFull?post_id=")) {
            String id = key.substring(key.indexOf('=') + 1);
            return List.of("47210911", "47151000", "46972907").contains(id) ? Fixtures.text("post-" + id + ".json") : null;
        }
        if (key.startsWith("forum.test/api/v1/board/1039/threads")) {
            return Fixtures.text("nexon-board-1039.json");
        }
        if (key.equals("forum.test/api/v1/thread/3568646?alias=bluearchive")) {
            return Fixtures.text("nexon-thread-3568646.json");
        }
        if (key.equals("yostar.test/api/news/list?typeId=0&pageNum=50&pageIndex=1")) {
            return Fixtures.text("yostar-news.json");
        }
        return null;
    }

    private BroadcastProperties properties(boolean enabled, boolean alerts) {
        return new BroadcastProperties(enabled, alerts, "https://hoyolab.test/", "https://forum.test", List.of("1039"), "https://yostar.test", null, CHANNELS,
                "https://youtube.test", 2, Duration.ofMinutes(30), Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(30), Duration.ofSeconds(1));
    }

    private BroadcastService service(boolean enabled, boolean alerts) {
        return new BroadcastService(client, properties(enabled, alerts), notifier, clock);
    }

    @Test
    void keepsNoticesThatTheForumMovedToEndedEvents() {
        // 방송이 끝나면 넥슨이 공지를 진행 이벤트(1039)에서 종료 이벤트(1053)로 옮긴다 (2026-11-12에 3568646이 그랬다)
        responder = key -> key.startsWith("forum.test/api/v1/board/1039/threads") ? "{\"threads\":[]}"
                : key.startsWith("forum.test/api/v1/board/1053/threads") ? Fixtures.text("nexon-board-1039.json")
                : realResponses(key);
        BroadcastProperties boards = new BroadcastProperties(true, true, "https://hoyolab.test/", "https://forum.test", List.of("1039", "1053"),
                "https://yostar.test", null, CHANNELS, "https://youtube.test", 2, Duration.ofMinutes(30), Duration.ofMinutes(1), Duration.ofMinutes(5),
                Duration.ofMinutes(30), Duration.ofSeconds(1));
        BroadcastService service = new BroadcastService(client, boards, notifier, clock);
        service.tick();

        assertThat(service.list("bluearchive").broadcasts()).filteredOn(b -> "kr".equals(b.region()))
                .extracting(Broadcast::id, Broadcast::noticeUrl).containsExactly(
                        tuple("bluearchive-kr-3568646-2", "https://forum.test/bluearchive/board_view?board=1053&thread=3568646"),
                        tuple("bluearchive-kr-3568646-1", "https://forum.test/bluearchive/board_view?board=1053&thread=3568646"));
    }

    @Test
    void readsEternalReturnBroadcastNoticesFromSteam() {
        // 이터널 리턴: 스팀 공지(한국어판) 목록 하나로 방송 안내를 읽는다 (유튜브 채널은 이 테스트에서 끈다)
        responder = key -> key.startsWith("steam.test/events/") ? Fixtures.text("../eternalreturn/events-ko.json") : realResponses(key);
        BroadcastProperties withEr = new BroadcastProperties(true, true, "https://hoyolab.test/", "https://forum.test", List.of("1039"),
                "https://yostar.test", "https://steam.test/events/ajaxgetpartnereventspageable/?appid=1049590&l=koreana", CHANNELS,
                "https://youtube.test", 2, Duration.ofMinutes(30), Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(30),
                Duration.ofSeconds(1));
        BroadcastService service = new BroadcastService(client, withEr, notifier, clock);
        service.tick();

        BroadcastList list = service.list("eternalreturn");
        assertThat(list.checkedAt()).isEqualTo(NOW);
        assertThat(list.broadcasts()).extracting(Broadcast::id, Broadcast::title, Broadcast::startsAt, Broadcast::watchUrl).containsExactly(
                tuple("eternalreturn-680765564125186489", "개발팀과의 만남 for Season 13", Instant.parse("2026-11-03T11:00:00Z"),
                        "https://www.youtube.com/@EternalReturnKR"));
        assertThat(count("steam.test/events/")).isEqualTo(1);
    }

    private long count(String prefix) {
        return requests.stream().filter(key -> key.startsWith(prefix)).count();
    }

    @Test
    void fetchesEveryGameAndServesThemSeparately() {
        BroadcastService service = service(true, true);
        service.tick();

        BroadcastList starrail = service.list("starrail");
        assertThat(starrail.checkedAt()).isEqualTo(NOW);
        assertThat(starrail.stale()).isFalse();
        assertThat(starrail.broadcasts()).extracting(Broadcast::id, Broadcast::watchUrl).containsExactly(
                tuple("starrail-4.7", "https://www.youtube.com/live/ODRQ2MXjKTY"),
                // 본문을 못 받은 공지는 공식 채널
                tuple("starrail-4.6", "https://www.youtube.com/@HonkaiStarRail_KR"),
                tuple("starrail-4.5", "https://www.youtube.com/@HonkaiStarRail_KR"));
        assertThat(service.list("genshin").broadcasts()).extracting(Broadcast::id, Broadcast::watchUrl).containsExactly(
                tuple("genshin-7.2", "https://hoyo.link/ytTbjVVwf"), tuple("genshin-7.1", "https://www.youtube.com/@GenshinImpact_KR"));
        assertThat(service.list("zzz").broadcasts()).extracting(Broadcast::id, Broadcast::watchUrl).containsExactly(
                tuple("zzz-3.3", "https://www.youtube.com/@ZZZ_KO"), tuple("zzz-3.2", "https://www.youtube.com/@ZZZ_KO"));
        // 블루 아카이브는 한섭 방송 공지와 일섭 페스·주년 방송을 함께 준다
        assertThat(service.list("bluearchive").broadcasts()).extracting(Broadcast::id, Broadcast::region, Broadcast::startsAt).containsExactly(
                tuple("bluearchive-kr-3568646-2", "kr", Instant.parse("2026-11-08T03:00:00Z")),
                tuple("bluearchive-kr-3568646-1", "kr", Instant.parse("2026-11-07T03:00:00Z")),
                tuple("bluearchive-jp-675", "jp", Instant.parse("2026-07-26T06:00:00Z")),
                tuple("bluearchive-jp-622", "jp", Instant.parse("2026-01-18T01:00:00Z")),
                tuple("bluearchive-jp-621", "jp", Instant.parse("2026-01-17T01:00:00Z")),
                tuple("bluearchive-jp-573", "jp", Instant.parse("2025-07-19T09:30:00Z")));
        assertThat(service.list("bluearchive").broadcasts().getFirst().noticeUrl())
                .isEqualTo("https://forum.test/bluearchive/board_view?board=1039&thread=3568646");
        // 명조는 공식 공지에 방송 안내가 없어서 비어 있다
        assertThat(service.list("wuwa").broadcasts()).isEmpty();
        assertThat(service.list("wuwa").checkedAt()).isEqualTo(NOW);

        // HoYoLAB에는 한국어로 묻고, 게임마다 두 쪽을 받는다. 포럼에는 언어 머리글을 붙이지 않는다
        assertThat(count("hoyolab.test/community/post/wapi/getNewsList")).isEqualTo(6);
        assertThat(languages.entrySet()).allSatisfy(entry -> assertThat(entry.getValue())
                .isEqualTo(entry.getKey().startsWith("hoyolab.test") ? "ko-kr" : null));
        // 방송 공지가 아닌 글은 본문을 받지 않는다
        assertThat(count("forum.test/api/v1/thread/")).isEqualTo(1);
        verify(notifier).announce(anyList(), eq(Duration.ofMinutes(30)));
    }

    @Test
    void readsEachNoticeOnceAndAgainOnlyAfterItIsEdited() {
        BroadcastService service = service(true, true);
        service.tick();
        long posts = count("hoyolab.test/community/post/wapi/getPostFull");
        assertThat(posts).isEqualTo(7);

        // 30분 안에는 다시 받지 않는다
        now = NOW.plus(Duration.ofMinutes(29));
        service.tick();
        assertThat(count("hoyolab.test/community/post/wapi/getNewsList")).isEqualTo(6);

        // 30분이 지나면 목록은 다시 받지만, 이미 읽은 본문은 받지 않는다 (못 받은 4개만 다시 묻는다)
        now = NOW.plus(Duration.ofMinutes(30));
        service.tick();
        assertThat(count("hoyolab.test/community/post/wapi/getNewsList")).isEqualTo(12);
        assertThat(count("hoyolab.test/community/post/wapi/getPostFull")).isEqualTo(posts + 4);
        assertThat(count("forum.test/api/v1/thread/")).isEqualTo(1);

        // 공지를 고치면(modifyDate가 바뀌면) 다시 읽는다
        String edited = Fixtures.text("nexon-board-1039.json").replace("\"modifyDate\":1793599156", "\"modifyDate\":1793699156");
        responder = key -> key.startsWith("forum.test/api/v1/board/") ? edited : realResponses(key);
        now = NOW.plus(Duration.ofMinutes(60));
        service.tick();
        assertThat(count("forum.test/api/v1/thread/")).isEqualTo(2);
        assertThat(service.list("bluearchive").broadcasts()).hasSize(6);
    }

    @Test
    void keepsWhatItHadWhenASourceFailsAndRetriesSoon() {
        BroadcastService service = service(true, true);
        service.tick();

        // HoYoLAB이 멈췄다: 블루 아카이브는 새로 받고, 원신 등은 예전 것을 그대로 보여 준다
        responder = key -> key.startsWith("hoyolab.test") ? null : realResponses(key);
        now = NOW.plus(Duration.ofMinutes(30));
        service.tick();
        BroadcastList genshin = service.list("genshin");
        assertThat(genshin.stale()).isTrue();
        assertThat(genshin.broadcasts()).extracting(Broadcast::id).containsExactly("genshin-7.2", "genshin-7.1");
        // 확인 시각은 마지막으로 받은 때, 블아는 이번에 새로 받았다
        assertThat(genshin.checkedAt()).isEqualTo(NOW);
        assertThat(service.list("bluearchive").checkedAt()).isEqualTo(now);
        assertThat(service.list("bluearchive").stale()).isFalse();

        // 5분 뒤에 다시 해 본다 (그 전에는 묻지 않는다)
        long before = count("hoyolab.test");
        now = now.plus(Duration.ofMinutes(4));
        service.tick();
        assertThat(count("hoyolab.test")).isEqualTo(before);
        responder = BroadcastServiceTest::realResponses;
        now = now.plus(Duration.ofMinutes(1));
        service.tick();
        assertThat(service.list("genshin").stale()).isFalse();
    }

    @Test
    void keepsTheJapaneseScheduleWhenOnlyBluearchiveJpFails() {
        BroadcastService service = service(true, true);
        service.tick();
        responder = key -> key.startsWith("yostar.test") ? "{\"meta\":{\"ok\":false}}" : realResponses(key);
        now = NOW.plus(Duration.ofMinutes(30));
        service.tick();
        BroadcastList ba = service.list("bluearchive");
        assertThat(ba.stale()).isTrue();
        assertThat(ba.broadcasts()).filteredOn(b -> "jp".equals(b.region())).hasSize(4);
        assertThat(ba.broadcasts()).filteredOn(b -> "kr".equals(b.region())).hasSize(2);
        // 블아 확인 시각은 한섭·일섭 중 오래된 쪽 (일섭은 처음 받은 때)
        assertThat(ba.checkedAt()).isEqualTo(NOW);
        // 다른 게임은 일섭 실패와 상관없다
        assertThat(service.list("genshin").stale()).isFalse();
        assertThat(service.list("genshin").checkedAt()).isEqualTo(now);
    }

    @Test
    void waitsBeforeRetryingWhenNothingCouldBeFetched() {
        responder = key -> null;
        BroadcastService service = service(true, true);
        service.tick();
        assertThat(service.list("genshin").checkedAt()).isNull();
        assertThat(service.list("genshin").stale()).isTrue();
        int asked = requests.size();
        now = NOW.plus(Duration.ofMinutes(1));
        service.tick();
        assertThat(requests).hasSize(asked);
        now = NOW.plus(Duration.ofMinutes(5));
        service.tick();
        assertThat(requests.size()).isGreaterThan(asked);
    }

    @Test
    void checksMoreOftenRightBeforeABroadcast() {
        // 블아 5주년 1일차(11월 7일 03:00 UTC) 50분 전: 그 방송의 출처(블아 한섭)만 5분마다 다시 받는다 (연기 공지를 놓치지 않게)
        now = Instant.parse("2026-11-07T02:10:00Z");
        BroadcastService service = service(true, true);
        service.tick();
        long lists = count("hoyolab.test/community/post/wapi/getNewsList");
        long boards = count("forum.test/api/v1/board/");
        long jp = count("yostar.test/");
        now = Instant.parse("2026-11-07T02:14:00Z");
        service.tick();
        assertThat(count("forum.test/api/v1/board/")).isEqualTo(boards);
        now = Instant.parse("2026-11-07T02:15:00Z");
        service.tick();
        assertThat(count("forum.test/api/v1/board/")).isEqualTo(boards * 2);
        // 일섭은 곧 할 방송이 없어서 다시 받지 않는다
        assertThat(count("yostar.test/")).isEqualTo(jp);
        // 원신·스타레일·젠레스는 30분 간격 그대로
        assertThat(count("hoyolab.test/community/post/wapi/getNewsList")).isEqualTo(lists);
        // 블아 확인 시각은 한섭·일섭 중 오래된 쪽 (일섭은 02:10에 받은 그대로)
        assertThat(service.list("bluearchive").checkedAt()).isEqualTo(Instant.parse("2026-11-07T02:10:00Z"));
        assertThat(service.list("genshin").checkedAt()).isEqualTo(Instant.parse("2026-11-07T02:10:00Z"));
        now = Instant.parse("2026-11-07T02:40:00Z");
        service.tick();
        assertThat(count("hoyolab.test/community/post/wapi/getNewsList")).isEqualTo(lists * 2);

        // 다가오는 방송이 없으면 30분 간격
        now = Instant.parse("2026-11-07T03:30:00Z");
        service.tick();
        long after = count("hoyolab.test/community/post/wapi/getNewsList");
        now = Instant.parse("2026-11-07T03:35:00Z");
        service.tick();
        assertThat(count("hoyolab.test/community/post/wapi/getNewsList")).isEqualTo(after);
    }

    @Test
    void doesNothingWhenTurnedOff() {
        BroadcastService service = service(false, true);
        service.tick();
        ScheduledTaskRegistrar registrar = new ScheduledTaskRegistrar();
        service.configureTasks(registrar);
        assertThat(registrar.getFixedDelayTaskList()).isEmpty();
        assertThat(requests).isEmpty();
        assertThat(service.list("genshin").broadcasts()).isEmpty();
        verify(notifier, never()).announce(anyList(), eq(Duration.ofMinutes(30)));

        ScheduledTaskRegistrar on = new ScheduledTaskRegistrar();
        service(true, true).configureTasks(on);
        assertThat(on.getFixedDelayTaskList()).hasSize(1);
    }

    @Test
    void fetchesButDoesNotAlertWhenAlertsAreOff() {
        BroadcastService service = service(true, false);
        service.tick();
        assertThat(service.list("starrail").broadcasts()).isNotEmpty();
        verify(notifier, never()).announce(anyList(), eq(Duration.ofMinutes(30)));
    }

    @Test
    void ignoresMisconfiguredAddresses() {
        YoutubeFeed youtube = mock(YoutubeFeed.class);
        BroadcastService service = new BroadcastService(client, new BroadcastProperties(true, true, "ftp://hoyolab.test", " ", List.of("../x"), "javascript:x", "javascript:y",
                Map.of("wuwa", "UCKuq0c-RXYaulECSuu5hFug/../x", "genshin", "UCcum1rCJ5GJeQ_xv0xrohqg"), "file:///etc/passwd", 2, null, null, null, null, null), notifier, youtube, clock);
        service.tick();
        assertThat(requests).isEmpty();
        assertThat(service.list("genshin").stale()).isTrue();
        verifyNoInteractions(youtube);
    }

    @Test
    void survivesBrokenAnswers() {
        responder = key -> "{not json";
        BroadcastService service = service(true, true);
        service.scheduled();
        assertThat(service.list("starrail").broadcasts()).isEmpty();
        assertThat(service.list("starrail").checkedAt()).isNull();
    }

    // ---- 명조 (공식 유튜브)

    private static final String ENDED = "{\"liveBroadcastDetails\":{\"isLiveNow\":false,\"startTimestamp\":\"2026-09-19T11:00:12+00:00\","
            + "\"endTimestamp\":\"2026-09-19T12:13:40+00:00\"}}";

    private final YoutubeFeed youtube = mock(YoutubeFeed.class);
    /** 영상 번호 → 영상 페이지 (없으면 500) */
    private final Map<String, String> watchPages = new HashMap<>();

    private BroadcastService wuwaService() {
        watchPages.put("Ic8dDOPKdlE", Fixtures.text("youtube-watch-Ic8dDOPKdlE.html"));
        watchPages.put("nMa_e5ChL6w", ENDED);
        responder = key -> key.startsWith("youtube.test/watch?v=") ? watchPages.get(key.substring(key.indexOf('=') + 1)) : realResponses(key);
        when(youtube.videos(WUWA_CHANNEL)).thenReturn(Optional.of(List.of(
                new YoutubeFeed.Video("Ic8dDOPKdlE", "『명조:워더링 웨이브』 3.8 버전 프리뷰 특별 방송", Instant.parse("2026-10-29T02:25:00Z"), false, null),
                new YoutubeFeed.Video("aaaaaaaaaaa", "｢여우를 소환하는 법｣ #명조 #명조워더링웨이브", Instant.parse("2026-10-28T10:00:00Z"), false, null),
                new YoutubeFeed.Video("nMa_e5ChL6w", "『명조:워더링 웨이브』 3.7 버전 프리뷰 특별 방송", Instant.parse("2026-09-17T02:00:00Z"), false, null))));
        return new BroadcastService(client, properties(true, true), notifier, youtube, clock);
    }

    private BroadcastService wuwaServiceWith(BroadcastVideos store) {
        wuwaService();
        return new BroadcastService(client, properties(true, true), notifier, youtube, store, clock);
    }

    private long watchRequests(String videoId) {
        return requests.stream().filter(("youtube.test/watch?v=" + videoId)::equals).count();
    }

    @Test
    void mapleStoryBroadcastsComeOnlyFromTheOfficialChannel() {
        String channel = "UCU_hKD03cUTCvnOJpEmKvCg";
        Map<String, String> channels = new java.util.HashMap<>(CHANNELS);
        channels.put("maplestory", channel);
        Map<String, String> watchPages = new HashMap<>();
        // 예약된 쇼케이스(12월 12일 오후 4시)와 끝난 Maple Now
        watchPages.put("mapleShow01", "{\"liveBroadcastDetails\":{\"isLiveNow\":false,\"startTimestamp\":\"2026-12-12T07:00:00+00:00\"}}");
        watchPages.put("3Dv6YPfzog8", "{\"liveBroadcastDetails\":{\"isLiveNow\":false,\"startTimestamp\":\"2026-11-12T08:00:00+00:00\",\"endTimestamp\":\"2026-11-12T09:30:00+00:00\"}}");
        responder = key -> key.startsWith("youtube.test/watch?v=") ? watchPages.get(key.substring(key.indexOf('=') + 1)) : realResponses(key);
        when(youtube.videos(channel)).thenReturn(Optional.of(List.of(
                new YoutubeFeed.Video("mapleShow01", "2026 MapleStory WINTER SHOWCASE - SELECTION", Instant.parse("2026-10-28T02:00:00Z"), false, null),
                new YoutubeFeed.Video("1ddYR2UQtZ8", "2026 WINTER SHOWCASE | SELECTION", Instant.parse("2026-10-27T09:48:41Z"), false, null),
                new YoutubeFeed.Video("3Dv6YPfzog8", "Maple Now | 김창섭 디렉터 (26.11.12)", Instant.parse("2026-10-26T09:31:00Z"), false, null))));
        BroadcastProperties properties = new BroadcastProperties(true, true, "https://hoyolab.test/", "https://forum.test", List.of("1039"), "https://yostar.test",
                null, channels, "https://youtube.test", 2, Duration.ofMinutes(30), Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(30),
                Duration.ofSeconds(1));
        BroadcastService service = new BroadcastService(client, properties, notifier, youtube, clock);
        service.tick();

        BroadcastList maple = service.list("maplestory");
        assertThat(maple.stale()).isFalse();
        assertThat(maple.checkedAt()).isEqualTo(NOW);
        assertThat(maple.broadcasts()).extracting(Broadcast::game, Broadcast::title, Broadcast::startsAt, Broadcast::watchUrl)
                .containsExactlyInAnyOrder(
                        tuple("maplestory", "2026 MapleStory WINTER SHOWCASE - SELECTION", Instant.parse("2026-12-12T07:00:00Z"),
                                "https://www.youtube.com/watch?v=mapleShow01"),
                        tuple("maplestory", "Maple Now | 김창섭 디렉터 (26.11.12)", Instant.parse("2026-11-12T08:00:00Z"),
                                "https://www.youtube.com/watch?v=3Dv6YPfzog8"));
        // 예고 영상은 열지 않고, 다른 게임 목록에 섞이지 않는다
        assertThat(watchRequests("1ddYR2UQtZ8")).isZero();
        assertThat(service.list("genshin").broadcasts()).noneMatch(b -> b.game().equals("maplestory"));
        assertThat(service.list("wuwa").broadcasts()).noneMatch(b -> b.game().equals("maplestory"));
    }

    @Test
    void silverPalaceBroadcastsComeOnlyFromTheOfficialChannel() {
        String channel = "UC53zdVfeiX0CSqm-pwol-3A";
        Map<String, String> channels = new java.util.HashMap<>(CHANNELS);
        channels.put("silverpalace", channel);
        Map<String, String> watchPages = new HashMap<>();
        // 끝난 출시 프리뷰 방송(12월 5일 저녁 9시 12분)과 예약된 다음 버전 방송
        watchPages.put("HzGn6Ywz0Sk", "{\"liveBroadcastDetails\":{\"isLiveNow\":false,\"startTimestamp\":\"2026-12-05T12:12:00+00:00\",\"endTimestamp\":\"2026-12-05T13:00:00+00:00\"}}");
        watchPages.put("spPreview11", "{\"liveBroadcastDetails\":{\"isLiveNow\":false,\"startTimestamp\":\"2026-12-26T12:00:00+00:00\"}}");
        responder = key -> key.startsWith("youtube.test/watch?v=") ? watchPages.get(key.substring(key.indexOf('=') + 1)) : realResponses(key);
        when(youtube.videos(channel)).thenReturn(Optional.of(List.of(
                new YoutubeFeed.Video("spPreview11", "Silver Palace | Version 1.1 Special Preview", Instant.parse("2026-10-28T02:00:00Z"), false, null),
                new YoutubeFeed.Video("Pc28JZs8caY", "Silver Palace | Cinderella Character Trailer - A Fairy Tale Buried Beneath the Ashes",
                        Instant.parse("2026-10-27T02:00:00Z"), false, null),
                new YoutubeFeed.Video("HzGn6Ywz0Sk", "Silver Palace | Official Launch Special Preview", Instant.parse("2026-10-26T12:12:00Z"), false, null))));
        BroadcastProperties properties = new BroadcastProperties(true, true, "https://hoyolab.test/", "https://forum.test", List.of("1039"), "https://yostar.test",
                null, channels, "https://youtube.test", 2, Duration.ofMinutes(30), Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(30),
                Duration.ofSeconds(1));
        BroadcastService service = new BroadcastService(client, properties, notifier, youtube, clock);
        service.tick();

        BroadcastList list = service.list("silverpalace");
        assertThat(list.stale()).isFalse();
        assertThat(list.checkedAt()).isEqualTo(NOW);
        assertThat(list.broadcasts()).extracting(Broadcast::game, Broadcast::title, Broadcast::startsAt, Broadcast::watchUrl)
                .containsExactlyInAnyOrder(
                        tuple("silverpalace", "Version 1.1 Special Preview", Instant.parse("2026-12-26T12:00:00Z"), "https://www.youtube.com/watch?v=spPreview11"),
                        tuple("silverpalace", "Official Launch Special Preview", Instant.parse("2026-12-05T12:12:00Z"), "https://www.youtube.com/watch?v=HzGn6Ywz0Sk"));
        // 캐릭터 PV는 열지 않고, 다른 게임 목록에 섞이지 않는다
        assertThat(watchRequests("Pc28JZs8caY")).isZero();
        assertThat(service.list("wuwa").broadcasts()).noneMatch(b -> b.game().equals("silverpalace"));
        assertThat(service.list("maplestory").broadcasts()).noneMatch(b -> b.game().equals("silverpalace"));
    }

    @Test
    void silverPalaceFillsThePastBroadcastFromTheLiveTab() {
        // 출시 프리뷰 방송이 새 영상에 밀려 RSS에서 빠진 뒤: 채널의 라이브 탭(영어)에서 찾아 지난 방송으로 보여 준다. 라이브 탭은 하루에 한 번만 연다
        String channel = "UC53zdVfeiX0CSqm-pwol-3A";
        Map<String, String> channels = new java.util.HashMap<>(CHANNELS);
        channels.put("silverpalace", channel);
        String streams = "youtube.test/channel/" + channel + "/streams?hl=en&gl=US";
        String page = streamsPage("HzGn6Ywz0Sk", "Silver Palace | Official Launch Special Preview");
        Map<String, String> watchPages = new HashMap<>();
        watchPages.put("HzGn6Ywz0Sk", "{\"liveBroadcastDetails\":{\"isLiveNow\":false,\"startTimestamp\":\"2026-12-05T12:12:00+00:00\"}}");
        responder = key -> key.equals(streams) ? page
                : key.startsWith("youtube.test/watch?v=") ? watchPages.get(key.substring(key.indexOf('=') + 1)) : realResponses(key);
        when(youtube.videos(channel)).thenReturn(Optional.of(List.of(
                new YoutubeFeed.Video("Pc28JZs8caY", "Silver Palace | Cinderella Character Trailer - A Fairy Tale Buried Beneath the Ashes",
                        Instant.parse("2026-10-27T02:00:00Z"), false, null))));
        BroadcastProperties properties = new BroadcastProperties(true, true, "https://hoyolab.test/", "https://forum.test", List.of("1039"), "https://yostar.test",
                null, channels, "https://youtube.test", 2, Duration.ofMinutes(30), Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(30),
                Duration.ofSeconds(1));
        BroadcastService service = new BroadcastService(client, properties, notifier, youtube, clock);
        for (int i = 0; i < 4; i++) {
            now = NOW.plus(Duration.ofMinutes(31L * i));
            service.tick();
        }
        assertThat(service.list("silverpalace").broadcasts()).extracting(Broadcast::id, Broadcast::title, Broadcast::startsAt)
                .containsExactly(tuple("silverpalace-yt-HzGn6Ywz0Sk", "Official Launch Special Preview", Instant.parse("2026-12-05T12:12:00Z")));
        assertThat(count(streams)).isEqualTo(1);
    }

    @Test
    void lostArkComesFromTheKoreanLiveTabToo() {
        // On Air 방송이 RSS에서 밀려나면 채널의 라이브 탭(한국어)에서 찾는다. 시각은 제목이 아니라 영상 페이지에서 읽는다
        String channel = "UCL3gnarNIeI_M0cFxjNYdAA";
        Map<String, String> channels = new java.util.HashMap<>(CHANNELS);
        channels.put("lostark", channel);
        String streams = "youtube.test/channel/" + channel + "/streams?hl=ko&gl=KR";
        String page = streamsPage("loaOnAir001", "[LIVE] 로스트아크 On Air l 2026.11.20 19:00");
        responder = key -> key.equals(streams) ? page
                : key.equals("youtube.test/watch?v=loaOnAir001")
                        ? "{\"liveBroadcastDetails\":{\"isLiveNow\":false,\"startTimestamp\":\"2026-11-20T10:00:00+00:00\"}}" : realResponses(key);
        when(youtube.videos(channel)).thenReturn(Optional.of(List.of(
                new YoutubeFeed.Video("loaTrailer1", "[로스트아크] 2026 윈터 쇼케이스 사전 안내", Instant.parse("2026-10-27T02:00:00Z"), false, null))));
        BroadcastProperties properties = new BroadcastProperties(true, true, "https://hoyolab.test/", "https://forum.test", List.of("1039"), "https://yostar.test",
                null, channels, "https://youtube.test", 2, Duration.ofMinutes(30), Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(30),
                Duration.ofSeconds(1));
        BroadcastService service = new BroadcastService(client, properties, notifier, youtube, clock);
        for (int i = 0; i < 4; i++) {
            now = NOW.plus(Duration.ofMinutes(31L * i));
            service.tick();
        }
        assertThat(service.list("lostark").broadcasts()).extracting(Broadcast::id, Broadcast::title, Broadcast::startsAt)
                .containsExactly(tuple("lostark-yt-loaOnAir001", "로스트아크 On Air | 2026.11.20 19:00", Instant.parse("2026-11-20T10:00:00Z")));
        assertThat(count(streams)).isEqualTo(1);
    }

    @Test
    void silverPalaceWithoutAChannelIsAnEmptyListNotAnError() {
        // 채널을 정하지 않으면(예전 설정) 받으러 가지 않는다
        BroadcastService service = wuwaService();
        service.tick();
        BroadcastList list = service.list("silverpalace");
        assertThat(list.broadcasts()).isEmpty();
        assertThat(list.stale()).isFalse();
        assertThat(list.checkedAt()).isNotNull();
    }

    @Test
    void mapleStoryWithoutAChannelIsAnEmptyListNotAnError() {
        // 채널을 정하지 않으면(예전 설정) 받으러 가지 않고, 다른 게임을 받은 때를 확인 시각으로 쓴다
        BroadcastService service = wuwaService();
        service.tick();
        BroadcastList maple = service.list("maplestory");
        assertThat(maple.broadcasts()).isEmpty();
        assertThat(maple.stale()).isFalse();
        assertThat(maple.checkedAt()).isNotNull();
    }

    @Test
    void wuwaBroadcastsFromOfficialChannel() {
        BroadcastService service = wuwaService();
        service.tick();

        BroadcastList wuwa = service.list("wuwa");
        assertThat(wuwa.stale()).isFalse();
        assertThat(wuwa.checkedAt()).isEqualTo(NOW);
        assertThat(wuwa.broadcasts()).extracting(Broadcast::id, Broadcast::game, Broadcast::title, Broadcast::startsAt, Broadcast::watchUrl)
                .containsExactly(
                        tuple("wuwa-3.8", "wuwa", "3.8 버전 프리뷰 특별 방송", Instant.parse("2026-11-06T11:00:00Z"), "https://www.youtube.com/watch?v=Ic8dDOPKdlE"),
                        tuple("wuwa-3.7", "wuwa", "3.7 버전 프리뷰 특별 방송", Instant.parse("2026-09-19T11:00:12Z"), "https://www.youtube.com/watch?v=nMa_e5ChL6w"));
        // 방송 영상만 열고, 다른 게임 목록에는 섞이지 않는다
        assertThat(watchRequests("Ic8dDOPKdlE")).isEqualTo(1);
        assertThat(watchRequests("nMa_e5ChL6w")).isEqualTo(1);
        assertThat(watchRequests("aaaaaaaaaaa")).isZero();
        assertThat(service.list("genshin").broadcasts()).noneMatch(b -> b.game().equals("wuwa"));
    }

    @Test
    void wuwaKeepsBroadcastsThatFellOffTheFeed() {
        BroadcastService service = wuwaService();
        service.tick();
        // 2026-11-18: 한국 채널이 하루에 영상 여러 편을 올려 3.8 방송 영상이 RSS(최근 15편)에서 밀려났다
        List<YoutubeFeed.Video> newer = new ArrayList<>();
        for (int i = 0; i < 15; i++) {
            newer.add(new YoutubeFeed.Video(String.format("newvideo%03d", i), "신연방 스토리 영상 " + i, Instant.parse("2026-11-18T03:00:00Z"), false, null));
        }
        when(youtube.videos(WUWA_CHANNEL)).thenReturn(Optional.of(newer));
        now = NOW.plus(Duration.ofMinutes(31));
        service.tick();

        assertThat(service.list("wuwa").broadcasts()).extracting(Broadcast::id, Broadcast::startsAt).containsExactly(
                tuple("wuwa-3.8", Instant.parse("2026-11-06T11:00:00Z")), tuple("wuwa-3.7", Instant.parse("2026-09-19T11:00:12Z")));
        // 이미 읽은 시작 시각을 그대로 쓴다 (영상 페이지를 다시 열지 않는다)
        assertThat(watchRequests("Ic8dDOPKdlE")).isEqualTo(1);
        assertThat(watchRequests("nMa_e5ChL6w")).isEqualTo(1);

        // 목록에 다시 보이지 않은 채 BROADCAST_MEMORY가 지나면 잊는다
        now = NOW.plus(BroadcastService.BROADCAST_MEMORY).plus(Duration.ofHours(1));
        service.tick();
        assertThat(service.list("wuwa").broadcasts()).isEmpty();
    }

    @Test
    void wuwaWatchPagesAreOpenedRarely() {
        BroadcastService service = wuwaService();
        service.tick();
        // 30분마다 RSS는 다시 받지만 영상 페이지는 다시 열지 않는다
        for (int i = 1; i <= 11; i++) {
            now = NOW.plus(Duration.ofMinutes(31L * i));
            service.tick();
        }
        assertThat(watchRequests("Ic8dDOPKdlE")).isEqualTo(1);
        // 6시간이 지나면 예약된 방송만 다시 본다 (미뤄졌는지). 끝난 방송은 다시 열지 않는다
        now = NOW.plus(Duration.ofHours(6)).plus(Duration.ofMinutes(31));
        service.tick();
        assertThat(watchRequests("Ic8dDOPKdlE")).isEqualTo(2);
        assertThat(watchRequests("nMa_e5ChL6w")).isEqualTo(1);
    }

    @Test
    void wuwaLooksOnceMoreBeforeStartAndFollowsDelay() {
        BroadcastService service = wuwaService();
        now = Instant.parse("2026-11-06T06:00:00Z");
        service.tick();
        // 시작 30분 전쯤 한 번 더 본다. 미뤄졌으면 새 시각을 쓴다
        watchPages.put("Ic8dDOPKdlE", "{\"liveBroadcastDetails\":{\"isLiveNow\":false,\"startTimestamp\":\"2026-11-06T12:00:00+00:00\"}}");
        now = Instant.parse("2026-11-06T10:25:00Z");
        service.tick();
        assertThat(watchRequests("Ic8dDOPKdlE")).isEqualTo(1);
        now = Instant.parse("2026-11-06T10:31:00Z");
        service.tick();
        assertThat(watchRequests("Ic8dDOPKdlE")).isEqualTo(2);
        assertThat(service.list("wuwa").broadcasts().getFirst().startsAt()).isEqualTo(Instant.parse("2026-11-06T12:00:00Z"));
    }

    @Test
    void wuwaKeepsKnownStartWhenWatchPageFails() {
        BroadcastService service = wuwaService();
        service.tick();
        // 유튜브가 확인 페이지로 돌려보내면(여기서는 500) 예전에 읽은 시각을 그대로 쓰고 1시간 뒤에 다시 본다
        watchPages.clear();
        now = NOW.plus(Duration.ofHours(6)).plus(Duration.ofMinutes(1));
        service.refresh(now, Set.of("wuwa"));
        assertThat(service.list("wuwa").broadcasts().getFirst().startsAt()).isEqualTo(Instant.parse("2026-11-06T11:00:00Z"));
        assertThat(watchRequests("Ic8dDOPKdlE")).isEqualTo(2);
        now = now.plus(Duration.ofMinutes(59));
        service.refresh(now, Set.of("wuwa"));
        assertThat(watchRequests("Ic8dDOPKdlE")).isEqualTo(2);
        now = now.plus(Duration.ofMinutes(1));
        service.refresh(now, Set.of("wuwa"));
        assertThat(watchRequests("Ic8dDOPKdlE")).isEqualTo(3);
    }

    @Test
    void wuwaUnknownStartIsShownThenRetried() {
        BroadcastService service = wuwaService();
        watchPages.clear();
        service.tick();
        assertThat(service.list("wuwa").broadcasts()).extracting(Broadcast::id, Broadcast::startsAt)
                // 시각을 모르는 3.8은 "시간 미정"으로 보이고, 오래된 3.7(예약한 지 21일 넘음)은 뺀다
                .containsExactly(tuple("wuwa-3.8", null));
        watchPages.put("Ic8dDOPKdlE", Fixtures.text("youtube-watch-Ic8dDOPKdlE.html"));
        now = NOW.plus(Duration.ofMinutes(31));
        service.tick();
        assertThat(service.list("wuwa").broadcasts().getFirst().startsAt()).isNull();
        now = NOW.plus(Duration.ofMinutes(62));
        service.tick();
        assertThat(service.list("wuwa").broadcasts().getFirst().startsAt()).isEqualTo(Instant.parse("2026-11-06T11:00:00Z"));
    }

    @Test
    void wuwaOpensFewWatchPagesPerRefresh() {
        // 영상마다 예약하고 12시간 뒤에 방송 (첫 영상만 아직 시작 전)
        responder = key -> key.startsWith("youtube.test/watch?v=video00000")
                ? live(NOW.minus(Duration.ofDays(key.charAt(key.length() - 1) - '0')).plus(Duration.ofHours(12)).toString())
                : realResponses(key);
        List<YoutubeFeed.Video> videos = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            videos.add(new YoutubeFeed.Video("video00000" + i, "『명조:워더링 웨이브』 3." + (8 - i) + " 버전 프리뷰 특별 방송",
                    NOW.minus(Duration.ofDays(i)), false, null));
        }
        when(youtube.videos(WUWA_CHANNEL)).thenReturn(Optional.of(videos));
        BroadcastService service = new BroadcastService(client, properties(true, true), notifier, youtube, clock);
        service.tick();
        assertThat(count("youtube.test/watch")).isEqualTo(BroadcastService.WATCH_PER_REFRESH);
        Instant first = NOW.plus(Duration.ofHours(12));
        Instant second = first.minus(Duration.ofDays(1));
        Instant third = first.minus(Duration.ofDays(2));
        Instant fourth = first.minus(Duration.ofDays(3));
        // 최근 네 개만 보여 준다
        assertThat(service.list("wuwa").broadcasts()).extracting(Broadcast::startsAt).containsExactly(first, second, third, null);
        // 나머지는 다음에 받을 때. 보여 주지 않는 다섯째 영상은 열지 않는다
        now = NOW.plus(Duration.ofMinutes(31));
        service.tick();
        now = NOW.plus(Duration.ofMinutes(62));
        service.tick();
        assertThat(count("youtube.test/watch")).isEqualTo(4);
        assertThat(service.list("wuwa").broadcasts()).extracting(Broadcast::startsAt).containsExactly(first, second, third, fourth);
    }

    @Test
    void wuwaKeepsPreviousListWhenFeedFails() {
        BroadcastService service = wuwaService();
        service.tick();
        // RSS도 라이브 탭도 받지 못하면 마지막으로 받은 목록으로 (라이브 탭은 한 시간에 한 번만)
        when(youtube.videos(WUWA_CHANNEL)).thenReturn(Optional.empty());
        now = NOW.plus(Duration.ofMinutes(31));
        service.tick();
        now = NOW.plus(Duration.ofMinutes(62));
        service.tick();
        BroadcastList wuwa = service.list("wuwa");
        assertThat(wuwa.stale()).isFalse();
        assertThat(wuwa.broadcasts()).extracting(Broadcast::id).containsExactly("wuwa-3.8", "wuwa-3.7");
        // 처음 받을 때 지난 방송을 채우려고 한 번(아는 방송이 셋보다 적다), RSS가 안 된 뒤로 한 번
        assertThat(count("youtube.test/channel/" + WUWA_CHANNEL + "/streams?hl=ko&gl=KR")).isEqualTo(2);
    }

    /** 방송 영상이 하나도 없는 채널 목록 (하루에 여러 편을 올려 방송 영상이 RSS에서 밀려난 때) */
    private static List<YoutubeFeed.Video> otherVideos() {
        List<YoutubeFeed.Video> videos = new ArrayList<>();
        for (int i = 0; i < 15; i++) {
            videos.add(new YoutubeFeed.Video(String.format("newvideo%03d", i), "신연방 스토리 영상 " + i, Instant.parse("2026-11-01T03:00:00Z"), false, null));
        }
        return videos;
    }

    @Test
    void wuwaFillsPastBroadcastsFromTheLiveTab() {
        // 2026-11-27: 서버를 다시 켜면 RSS(최근 15편)에 방송 영상이 없어서 지난 방송이 비어 있었다. 채널 라이브 탭에서 채운다
        when(youtube.videos(WUWA_CHANNEL)).thenReturn(Optional.of(otherVideos()));
        watchPages.put("Ic8dDOPKdlE", Fixtures.text("youtube-watch-Ic8dDOPKdlE.html"));
        watchPages.put("nMa_e5ChL6w", ENDED);
        watchPages.put("URrFKyAoPw4", live("2026-08-08T11:00:00+00:00"));
        responder = key -> key.equals("youtube.test/channel/" + WUWA_CHANNEL + "/streams?hl=ko&gl=KR") ? Fixtures.text("youtube-streams-wuwa.html")
                : key.startsWith("youtube.test/watch?v=") ? watchPages.get(key.substring(key.indexOf('=') + 1)) : realResponses(key);
        BroadcastService service = new BroadcastService(client, properties(true, true), notifier, youtube, clock);
        service.tick();

        assertThat(service.list("wuwa").broadcasts()).extracting(Broadcast::id, Broadcast::startsAt, Broadcast::watchUrl).containsExactly(
                tuple("wuwa-3.8", Instant.parse("2026-11-06T11:00:00Z"), "https://www.youtube.com/watch?v=Ic8dDOPKdlE"),
                tuple("wuwa-3.7", Instant.parse("2026-09-19T11:00:12Z"), "https://www.youtube.com/watch?v=nMa_e5ChL6w"),
                tuple("wuwa-3.6", Instant.parse("2026-08-08T11:00:00Z"), "https://www.youtube.com/watch?v=URrFKyAoPw4"));
        assertThat(watchRequests("ZrlP-SqEKbE")).isZero();
        // 채운 방송은 기억해 두고, RSS에 방송이 없는 동안 라이브 탭은 하루에 한 번만 다시 본다
        for (int i = 1; i <= 4; i++) {
            now = NOW.plus(Duration.ofMinutes(31L * i));
            service.tick();
        }
        assertThat(count("youtube.test/channel/" + WUWA_CHANNEL + "/streams?hl=ko&gl=KR")).isEqualTo(1);
        now = NOW.plus(Duration.ofDays(2));
        service.tick();
        assertThat(count("youtube.test/channel/" + WUWA_CHANNEL + "/streams?hl=ko&gl=KR")).isEqualTo(2);
        assertThat(service.list("wuwa").broadcasts()).extracting(Broadcast::id).containsExactly("wuwa-3.8", "wuwa-3.7", "wuwa-3.6");
        // 끝난 방송의 영상 페이지는 한 번만 연다
        assertThat(watchRequests("nMa_e5ChL6w")).isEqualTo(1);
        assertThat(watchRequests("URrFKyAoPw4")).isEqualTo(1);
    }

    @Test
    void wuwaShowsNewestBroadcastsEvenWhenOldOnesAreRemembered() {
        // 2026-11-28: 예전에 고른 옛 방송(2.6·2.7·3.1·3.2)만 기억해 두고 "셋 넘게 안다"며 라이브 탭을 다시 열지 않아서
        // 최근 방송(3.3~3.8)이 빠지고 옛 방송이 보였다
        when(youtube.videos(WUWA_CHANNEL)).thenReturn(Optional.of(List.of(
                yt("oldvideo026", "『명조:워더링 웨이브』 2.6 버전 프리뷰 특별 방송", "2025-08-14T02:00:00Z"),
                yt("oldvideo027", "『명조:워더링 웨이브』 2.7 버전 프리뷰 특별 방송", "2025-09-24T02:00:00Z"),
                yt("oldvideo031", "『명조:워더링 웨이브』 3.1 버전 프리뷰 특별 방송", "2026-01-21T02:00:00Z"),
                yt("oldvideo032", "『명조:워더링 웨이브』 3.2 버전 프리뷰 특별 방송", "2026-03-11T02:00:00Z"))));
        for (String id : List.of("oldvideo026", "oldvideo027", "oldvideo031", "oldvideo032")) {
            watchPages.put(id, ENDED);
        }
        watchPages.put("Ic8dDOPKdlE", Fixtures.text("youtube-watch-Ic8dDOPKdlE.html"));
        watchPages.put("nMa_e5ChL6w", ENDED);
        watchPages.put("URrFKyAoPw4", live("2026-08-08T11:00:00+00:00"));
        responder = key -> key.equals("youtube.test/channel/" + WUWA_CHANNEL + "/streams?hl=ko&gl=KR") ? Fixtures.text("youtube-streams-wuwa.html")
                : key.startsWith("youtube.test/watch?v=") ? watchPages.get(key.substring(key.indexOf('=') + 1)) : realResponses(key);
        BroadcastService service = new BroadcastService(client, properties(true, true), notifier, youtube, clock);
        service.tick();
        // 옛 방송은 기억만 하고 RSS에서는 빠진다 (방송 영상이 하나도 없는 날)
        when(youtube.videos(WUWA_CHANNEL)).thenReturn(Optional.of(otherVideos()));
        now = NOW.plus(BroadcastService.PAST_EVERY).plus(Duration.ofMinutes(31));
        for (int i = 0; i < 4; i++) {
            now = now.plus(Duration.ofMinutes(31));
            service.tick();
        }

        // 라이브 탭에서 찾은 최근 방송이 기억해 둔 옛 방송보다 앞에 온다
        assertThat(service.list("wuwa").broadcasts()).extracting(Broadcast::id).startsWith("wuwa-3.8", "wuwa-3.7", "wuwa-3.6");
    }

    /** 채널 라이브 탭 페이지 (끝난 방송만, 최신 먼저) */
    private static String streamsPage(String... idAndTitle) {
        StringBuilder html = new StringBuilder("<html><script>var ytInitialData = {\"items\":[");
        for (int i = 0; i < idAndTitle.length; i += 2) {
            html.append("{\"richItemRenderer\":{\"content\":{\"lockupViewModel\":{\"contentImage\":{\"thumbnailViewModel\":{\"overlays\":[")
                    .append("{\"thumbnailBottomOverlayViewModel\":{\"badges\":[{\"thumbnailBadgeViewModel\":{\"text\":\"1:10:00\"}}]}}]}},")
                    .append("\"metadata\":{\"lockupMetadataViewModel\":{\"title\":{\"content\":\"").append(idAndTitle[i + 1]).append("\"}}},")
                    .append("\"contentId\":\"").append(idAndTitle[i]).append("\",\"contentType\":\"LOCKUP_CONTENT_TYPE_VIDEO\"}}}},");
        }
        return html.append("]};</script></html>").toString();
    }

    @Test
    void wuwaFillsAsManyPastBroadcastsAsItShows() {
        // 2026-11-30: 라이브 탭에서 셋만 채워서 넷째 자리에 기억해 둔 옛 방송(3.4)이 들어가 3.5가 건너뛰어 보였다
        when(youtube.videos(WUWA_CHANNEL)).thenReturn(Optional.of(List.of(
                yt("oldvideo034", "『명조:워더링 웨이브』 3.4 버전 프리뷰 특별 방송", "2026-05-27T02:00:00Z"))));
        String page = streamsPage("video038aaa", "『명조:워더링 웨이브』 3.8 버전 프리뷰 특별 방송",
                "video037aaa", "『명조:워더링 웨이브』 3.7 버전 프리뷰 특별 방송",
                "video036aaa", "『명조:워더링 웨이브』 3.6 버전 프리뷰 특별 방송",
                "video035aaa", "『명조:워더링 웨이브』 3.5 버전 프리뷰 특별 방송",
                "oldvideo034", "『명조:워더링 웨이브』 3.4 버전 프리뷰 특별 방송");
        watchPages.put("oldvideo034", live("2026-05-29T11:00:00+00:00"));
        watchPages.put("video035aaa", live("2026-07-10T11:00:00+00:00"));
        watchPages.put("video036aaa", live("2026-08-07T11:00:00+00:00"));
        watchPages.put("video037aaa", live("2026-09-19T11:00:00+00:00"));
        watchPages.put("video038aaa", live("2026-11-06T11:00:00+00:00"));
        responder = key -> key.equals("youtube.test/channel/" + WUWA_CHANNEL + "/streams?hl=ko&gl=KR") ? page
                : key.startsWith("youtube.test/watch?v=") ? watchPages.get(key.substring(key.indexOf('=') + 1)) : realResponses(key);
        BroadcastService service = new BroadcastService(client, properties(true, true), notifier, youtube, clock);
        for (int i = 0; i < 4; i++) {
            now = NOW.plus(Duration.ofMinutes(31L * i));
            service.tick();
        }
        assertThat(service.list("wuwa").broadcasts()).extracting(Broadcast::id).containsExactly("wuwa-3.8", "wuwa-3.7", "wuwa-3.6", "wuwa-3.5");
    }

    @Test
    void wuwaOpensTheLiveTabOnceADayWhenItHasNothing() {
        // 라이브 탭에도 방송이 없으면(또는 받지 못하면) 하루에 한 번만 다시 본다
        when(youtube.videos(WUWA_CHANNEL)).thenReturn(Optional.of(otherVideos()));
        BroadcastService service = new BroadcastService(client, properties(true, true), notifier, youtube, clock);
        for (int i = 0; i <= 40; i++) {
            now = NOW.plus(Duration.ofMinutes(31L * i));
            service.tick();
        }
        assertThat(service.list("wuwa").broadcasts()).isEmpty();
        assertThat(service.list("wuwa").stale()).isFalse();
        assertThat(count("youtube.test/channel/" + WUWA_CHANNEL + "/streams?hl=ko&gl=KR")).isEqualTo(1);
        now = NOW.plus(BroadcastService.PAST_EVERY).plus(Duration.ofMinutes(31));
        service.tick();
        assertThat(count("youtube.test/channel/" + WUWA_CHANNEL + "/streams?hl=ko&gl=KR")).isEqualTo(2);
    }

    private static BroadcastVideos videoStore() throws IOException {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                "jdbc:h2:mem:broadcast-" + UUID.randomUUID() + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "");
        JdbcClient jdbc = JdbcClient.create(dataSource);
        // 실제 마이그레이션 SQL로 표를 만든다
        jdbc.sql(Files.readString(Path.of("src/main/resources/db/migration/V10__broadcast_video.sql"), StandardCharsets.UTF_8)).update();
        return new BroadcastVideos(jdbc);
    }

    @Test
    void rememberedBroadcastsSurviveARestart() throws IOException {
        BroadcastVideos store = videoStore();
        watchPages.put("Ic8dDOPKdlE", Fixtures.text("youtube-watch-Ic8dDOPKdlE.html"));
        watchPages.put("nMa_e5ChL6w", ENDED);
        responder = key -> key.startsWith("youtube.test/watch?v=") ? watchPages.get(key.substring(key.indexOf('=') + 1)) : realResponses(key);
        when(youtube.videos(WUWA_CHANNEL)).thenReturn(Optional.of(List.of(
                new YoutubeFeed.Video("Ic8dDOPKdlE", "『명조:워더링 웨이브』 3.8 버전 프리뷰 특별 방송", Instant.parse("2026-10-29T02:25:00Z"), false, null),
                new YoutubeFeed.Video("nMa_e5ChL6w", "『명조:워더링 웨이브』 3.7 버전 프리뷰 특별 방송", Instant.parse("2026-09-17T02:00:00Z"), false, null))));
        new BroadcastService(client, properties(true, true), notifier, youtube, store, clock).tick();
        assertThat(store.all()).extracting(BroadcastVideos.Row::source, row -> row.video().id(), BroadcastVideos.Row::startsAt, BroadcastVideos.Row::seenAt)
                .containsExactlyInAnyOrder(tuple("wuwa", "Ic8dDOPKdlE", Instant.parse("2026-11-06T11:00:00Z"), NOW),
                        tuple("wuwa", "nMa_e5ChL6w", Instant.parse("2026-09-19T11:00:12Z"), NOW));

        // 서버를 다시 켰는데(업데이트) 그 사이 방송 영상이 RSS에서 밀려났다
        when(youtube.videos(WUWA_CHANNEL)).thenReturn(Optional.of(otherVideos()));
        now = NOW.plus(Duration.ofDays(3));
        BroadcastService restarted = new BroadcastService(client, properties(true, true), notifier, youtube, store, clock);
        restarted.tick();

        assertThat(restarted.list("wuwa").broadcasts()).extracting(Broadcast::id, Broadcast::title, Broadcast::startsAt, Broadcast::watchUrl).containsExactly(
                tuple("wuwa-3.8", "3.8 버전 프리뷰 특별 방송", Instant.parse("2026-11-06T11:00:00Z"), "https://www.youtube.com/watch?v=Ic8dDOPKdlE"),
                tuple("wuwa-3.7", "3.7 버전 프리뷰 특별 방송", Instant.parse("2026-09-19T11:00:12Z"), "https://www.youtube.com/watch?v=nMa_e5ChL6w"));
        // 끝난 방송은 적어 둔 시작 시각을 쓰고 영상 페이지를 다시 열지 않는다. 예약된 방송만 한 번 다시 본다 (꺼져 있던 동안 미뤄졌는지)
        assertThat(watchRequests("nMa_e5ChL6w")).isEqualTo(1);
        assertThat(watchRequests("Ic8dDOPKdlE")).isEqualTo(2);

        // 목록에서 못 본 지 BROADCAST_MEMORY가 지나면 DB에서도 지운다
        now = NOW.plus(BroadcastService.BROADCAST_MEMORY).plus(Duration.ofHours(1));
        restarted.tick();
        assertThat(restarted.list("wuwa").broadcasts()).isEmpty();
        assertThat(store.all()).isEmpty();
    }

    @Test
    void lastSeenTimeIsWrittenOnlyNowAndThen() throws IOException {
        BroadcastVideos store = videoStore();
        BroadcastService service = wuwaServiceWith(store);
        service.tick();
        // 30분마다 받아도 DB의 "마지막으로 본 때"는 6시간에 한 번만 고친다
        now = NOW.plus(Duration.ofMinutes(31));
        service.tick();
        assertThat(store.all()).extracting(BroadcastVideos.Row::seenAt).containsOnly(NOW);
        now = NOW.plus(Duration.ofHours(6)).plus(Duration.ofMinutes(31));
        service.tick();
        assertThat(store.all()).extracting(BroadcastVideos.Row::seenAt).containsOnly(now);
    }

    @Test
    void stopsOpeningYoutubePagesWhenAskedToVerify() {
        // 유튜브가 확인 페이지로 돌려보내면 우회하지 않고 6시간 동안 영상 페이지·라이브 탭을 열지 않는다 (RSS는 계속 본다)
        responder = key -> key.startsWith("youtube.test/") ? SORRY : realResponses(key);
        when(youtube.videos(WUWA_CHANNEL)).thenReturn(Optional.of(List.of(
                new YoutubeFeed.Video("Ic8dDOPKdlE", "『명조:워더링 웨이브』 3.8 버전 프리뷰 특별 방송", Instant.parse("2026-10-29T02:25:00Z"), false, null),
                new YoutubeFeed.Video("nMa_e5ChL6w", "『명조:워더링 웨이브』 3.7 버전 프리뷰 특별 방송", Instant.parse("2026-10-28T02:00:00Z"), false, null))));
        BroadcastService service = new BroadcastService(client, properties(true, true), notifier, youtube, clock);
        service.tick();
        assertThat(count("youtube.test/")).isEqualTo(1);
        // 시각은 모르지만 방송과 보러 가는 곳은 보여 준다 (알림은 시각을 알 때만)
        assertThat(service.list("wuwa").broadcasts()).extracting(Broadcast::id, Broadcast::startsAt, Broadcast::watchUrl).containsExactly(
                tuple("wuwa-3.8", null, "https://www.youtube.com/watch?v=Ic8dDOPKdlE"), tuple("wuwa-3.7", null, "https://www.youtube.com/watch?v=nMa_e5ChL6w"));
        for (int i = 1; i <= 11; i++) {
            now = NOW.plus(Duration.ofMinutes(31L * i));
            service.tick();
        }
        assertThat(count("youtube.test/")).isEqualTo(1);
        verify(youtube, org.mockito.Mockito.atLeast(12)).videos(WUWA_CHANNEL);
        // 6시간이 지나면 다시 본다
        responder = key -> key.startsWith("youtube.test/watch?v=Ic8dDOPKdlE") ? Fixtures.text("youtube-watch-Ic8dDOPKdlE.html") : realResponses(key);
        now = NOW.plus(Duration.ofHours(6)).plus(Duration.ofMinutes(31));
        service.tick();
        assertThat(service.list("wuwa").broadcasts().getFirst().startsAt()).isEqualTo(Instant.parse("2026-11-06T11:00:00Z"));
    }

    @Test
    void wuwaFailsWhenNothingWasEverFetched() {
        BroadcastService service = new BroadcastService(client, properties(true, true), notifier, youtube, clock);
        service.tick();
        assertThat(service.list("wuwa").stale()).isTrue();
        assertThat(service.list("wuwa").checkedAt()).isNull();
    }

    @Test
    void wuwaReadsTheChannelLiveTabWhenRssIsDown() {
        // 유튜브 RSS가 몇 시간씩 404일 때: 채널 라이브 탭에서 방송 영상을 찾는다
        when(youtube.videos(WUWA_CHANNEL)).thenReturn(Optional.empty());
        watchPages.put("Ic8dDOPKdlE", Fixtures.text("youtube-watch-Ic8dDOPKdlE.html"));
        watchPages.put("nMa_e5ChL6w", ENDED);
        watchPages.put("URrFKyAoPw4", live("2026-08-08T11:00:00+00:00"));
        responder = key -> key.equals("youtube.test/channel/" + WUWA_CHANNEL + "/streams?hl=ko&gl=KR") ? Fixtures.text("youtube-streams-wuwa.html")
                : key.startsWith("youtube.test/watch?v=") ? watchPages.get(key.substring(key.indexOf('=') + 1)) : realResponses(key);
        BroadcastService service = new BroadcastService(client, properties(true, true), notifier, youtube, clock);
        service.tick();
        BroadcastList wuwa = service.list("wuwa");
        assertThat(wuwa.stale()).isFalse();
        assertThat(wuwa.broadcasts()).extracting(Broadcast::id, Broadcast::startsAt, Broadcast::watchUrl).containsExactly(
                tuple("wuwa-3.8", Instant.parse("2026-11-06T11:00:00Z"), "https://www.youtube.com/watch?v=Ic8dDOPKdlE"),
                tuple("wuwa-3.7", Instant.parse("2026-09-19T11:00:12Z"), "https://www.youtube.com/watch?v=nMa_e5ChL6w"),
                tuple("wuwa-3.6", Instant.parse("2026-08-08T11:00:00Z"), "https://www.youtube.com/watch?v=URrFKyAoPw4"));
        // 끝난 방송은 올린 때를 몰라서 시작 시각으로 둔다
        assertThat(wuwa.broadcasts().get(1).postedAt()).isEqualTo(Instant.parse("2026-09-19T11:00:12Z"));
        // 카운트다운 영상은 열지 않는다
        assertThat(watchRequests("ZrlP-SqEKbE")).isZero();
        // 라이브 탭은 한 시간에 한 번만 (그 사이에는 받아 둔 목록)
        now = NOW.plus(Duration.ofMinutes(31));
        service.tick();
        assertThat(count("youtube.test/channel/" + WUWA_CHANNEL + "/streams?hl=ko&gl=KR")).isEqualTo(1);
        now = NOW.plus(Duration.ofMinutes(61));
        service.tick();
        assertThat(count("youtube.test/channel/" + WUWA_CHANNEL + "/streams?hl=ko&gl=KR")).isEqualTo(2);
    }

    // ---- 다른 게임: 공식 유튜브 예약 라이브로 공지를 채운다

    private static YoutubeFeed.Video yt(String id, String title, String published) {
        return new YoutubeFeed.Video(id, title, Instant.parse(published), false, null);
    }

    private static String live(String start) {
        return "{\"liveBroadcastDetails\":{\"isLiveNow\":false,\"startTimestamp\":\"" + start + "\"}}";
    }

    private BroadcastService youtubeService() {
        responder = key -> key.startsWith("youtube.test/watch?v=") ? watchPages.get(key.substring(key.indexOf('=') + 1)) : realResponses(key);
        return new BroadcastService(client, properties(true, true), notifier, youtube, clock);
    }

    @Test
    void noticesGetTheLiveVideoInsteadOfTheChannel() {
        // 공지 본문에서 방송 주소를 찾지 못해 채널로 둔 방송은 유튜브 영상으로 바꾼다. 공지에 있는 주소와 시각은 그대로
        when(youtube.videos("UCcum1rCJ5GJeQ_xv0xrohqg")).thenReturn(Optional.of(List.of(
                yt("gi72aaaaaaa", "원신｜7.2 버전 특별 방송", "2026-10-08T03:00:00Z"),
                yt("gi71aaaaaaa", "원신｜7.1 버전 특별 방송", "2026-08-27T03:00:00Z"))));
        when(youtube.videos("UCmry1hfaRHI_iTfxUMhC8mA")).thenReturn(Optional.of(List.of(
                yt("zzzpvaaaaaa", "3.3 버전 PV 「다시 하늘을 향해」 | 젠레스 존 제로", "2026-10-20T03:00:00Z"),
                yt("zzz33aaaaaa", "〈젠레스 존 제로〉 3.3 버전 「다시 하늘을 향해」 특별 방송", "2026-10-10T03:00:00Z"))));
        BroadcastService service = youtubeService();
        service.tick();

        assertThat(service.list("genshin").broadcasts()).extracting(Broadcast::id, Broadcast::watchUrl).containsExactly(
                tuple("genshin-7.2", "https://hoyo.link/ytTbjVVwf"), tuple("genshin-7.1", "https://www.youtube.com/watch?v=gi71aaaaaaa"));
        assertThat(service.list("zzz").broadcasts()).extracting(Broadcast::id, Broadcast::watchUrl).containsExactly(
                tuple("zzz-3.3", "https://www.youtube.com/watch?v=zzz33aaaaaa"), tuple("zzz-3.2", "https://www.youtube.com/@ZZZ_KO"));
        // 공지가 있으면 영상 페이지는 열지 않는다 (공지 시각을 쓴다)
        assertThat(count("youtube.test/watch")).isZero();
        // 채널 RSS를 받지 못해도 마지막으로 받은 것으로 맞춘다
        when(youtube.videos("UCcum1rCJ5GJeQ_xv0xrohqg")).thenReturn(Optional.empty());
        now = NOW.plus(Duration.ofMinutes(31));
        service.tick();
        assertThat(service.list("genshin").broadcasts().get(1).watchUrl()).isEqualTo("https://www.youtube.com/watch?v=gi71aaaaaaa");
        assertThat(service.list("genshin").stale()).isFalse();
    }

    @Test
    void liveScheduledBeforeTheNoticeIsShown() {
        // 공지가 아직 없는 7.3 방송: 유튜브 예약 시각으로 보여 준다 (나중에 공지가 오면 같은 id라 알림은 한 번)
        watchPages.put("gi73aaaaaaa", live("2026-11-20T11:00:00+00:00"));
        when(youtube.videos("UCcum1rCJ5GJeQ_xv0xrohqg")).thenReturn(Optional.of(List.of(
                yt("gi73aaaaaaa", "원신｜7.3 버전 특별 방송", "2026-11-01T03:00:00Z"),
                yt("gi72aaaaaaa", "원신｜7.2 버전 특별 방송", "2026-10-08T03:00:00Z"),
                // 공지에 있는 버전보다 옛 버전은 끝난 방송이라 더하지 않는다
                yt("gi70aaaaaaa", "원신｜7.0 버전 특별 방송", "2026-07-20T03:00:00Z"))));
        BroadcastService service = youtubeService();
        service.tick();
        assertThat(service.list("genshin").broadcasts()).extracting(Broadcast::id, Broadcast::title, Broadcast::startsAt, Broadcast::watchUrl, Broadcast::noticeUrl)
                .startsWith(tuple("genshin-7.3", "7.3 버전 특별 방송", Instant.parse("2026-11-20T11:00:00Z"), "https://www.youtube.com/watch?v=gi73aaaaaaa", null));
        assertThat(watchRequests("gi73aaaaaaa")).isEqualTo(1);
        assertThat(watchRequests("gi72aaaaaaa")).isZero();
        assertThat(watchRequests("gi70aaaaaaa")).isZero();
        assertThat(service.list("genshin").broadcasts()).noneMatch(b -> b.id().equals("genshin-7.0"));
        assertThat(BroadcastService.compareVersions("3.10", "3.9")).isPositive();
        assertThat(BroadcastService.compareVersions("7.2", "7.2")).isZero();
    }

    @Test
    void blueArchiveLivesMatchNoticesByStartTime() {
        // 일섭: 시작 시각이 같은 공지가 있으면 공지(방송 주소 포함)를 그대로, 공지가 아직 없는 페스 라이브는 더한다. 분기 방송(SP)은 보지 않는다
        watchPages.put("bajpday1aaa", live("2026-01-17T01:00:05+00:00"));
        watchPages.put("bajpspaaaaa", live("2026-10-25T10:00:00+00:00"));
        watchPages.put("bajpnextaaa", live("2027-01-16T01:00:00+00:00"));
        when(youtube.videos("UCmgf8DJrAXFnU7j3u0kklUQ")).thenReturn(Optional.of(List.of(
                yt("bajpnextaaa", "ブルアカふぇす！～3つめのごー！～ スペシャルステージ Day1", "2026-11-01T03:00:00Z"),
                yt("bajpspaaaaa", "ブルアカらいぶ！秋の夜長、いかがおすごしですか？SP", "2026-10-20T03:00:00Z"),
                yt("bajpday1aaa", "ブルアカふぇす！～ごー！ごー！！先生♪～ スペシャルステージ Day1", "2026-01-10T03:00:00Z"))));
        // 한섭: 공지에 있는 라이브는 그대로, 공지에 없는 라이브(4.5주년)는 유튜브 방송으로 더한다
        watchPages.put("bakr5day1aa", live("2026-11-07T03:00:00+00:00"));
        watchPages.put("bakr45aaaaa", live("2026-05-16T03:00:00+00:00"));
        when(youtube.videos("UCj0iColXMAjPA92rH-AXVGQ")).thenReturn(Optional.of(List.of(
                yt("bakr5day1aa", "[블루 아카이브] 키보토스 라이브 ~5주년 특별 생방송~ 1일차", "2026-10-30T03:00:00Z"),
                yt("bakr45aaaaa", "[블루 아카이브] 키보토스 라이브 ~4.5주년 특별 생방송~", "2026-05-10T03:00:00Z"))));
        BroadcastService service = youtubeService();
        service.tick();
        // 영상 페이지는 모든 게임을 합쳐 한 번에 몇 개만 연다 (나머지는 다음에)
        assertThat(count("youtube.test/watch")).isEqualTo(BroadcastService.WATCH_PER_REFRESH);
        now = NOW.plus(Duration.ofMinutes(31));
        service.tick();

        List<Broadcast> ba = service.list("bluearchive").broadcasts();
        assertThat(ba).filteredOn(b -> "kr".equals(b.region())).extracting(Broadcast::id, Broadcast::title, Broadcast::watchUrl).containsExactly(
                tuple("bluearchive-kr-3568646-2", "5주년 특별 생방송 (2일차)", "https://www.youtube.com/live/Xitk8QV_n_g"),
                tuple("bluearchive-kr-3568646-1", "5주년 특별 생방송 (1일차)", "https://www.youtube.com/live/LHjOwvjrrVE"),
                tuple("bluearchive-kr-yt-bakr45aaaaa", "키보토스 라이브 ~4.5주년 특별 생방송~", "https://www.youtube.com/watch?v=bakr45aaaaa"));
        assertThat(ba).filteredOn(b -> "jp".equals(b.region())).extracting(Broadcast::id, Broadcast::title, Broadcast::startsAt, Broadcast::watchUrl)
                .containsExactly(
                        tuple("bluearchive-jp-yt-bajpnextaaa", "ブルアカふぇす！～3つめのごー！～ スペシャルステージ Day1", Instant.parse("2027-01-16T01:00:00Z"),
                                "https://www.youtube.com/watch?v=bajpnextaaa"),
                        tuple("bluearchive-jp-675", "ブルーアーカイブ5.5周年生放送 ～これが本当のごー！ごー！！です♪～", Instant.parse("2026-07-26T06:00:00Z"), "https://www.youtube.com/live/tQ4z_gAngHc"),
                        tuple("bluearchive-jp-622", "ブルアカふぇす！～ごー！ごー！！先生♪～ スペシャルステージ Day2生中継", Instant.parse("2026-01-18T01:00:00Z"), "https://www.youtube.com/live/kgCwc2EHDgY"),
                        // 시작 시각이 같은 라이브는 같은 방송으로 보고 따로 더하지 않는다
                        tuple("bluearchive-jp-621", "ブルアカふぇす！～ごー！ごー！！先生♪～ スペシャルステージ Day1生中継", Instant.parse("2026-01-17T01:00:00Z"), "https://www.youtube.com/live/mdafTit0lTA"));
        assertThat(watchRequests("bajpspaaaaa")).isZero();
        assertThat(count("youtube.test/watch")).isEqualTo(4);
    }
}
