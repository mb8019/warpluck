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

import java.net.URI;
import java.nio.charset.StandardCharsets;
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
import java.util.function.Function;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.web.client.RestClient;

import io.github.mb8019.warpluck.notify.BroadcastNotifier;
import io.github.mb8019.warpluck.notify.YoutubeFeed;

class BroadcastServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-02T06:00:00Z");
    private static final String WUWA_CHANNEL = "UC0Bi5KMcECRVYis5Gb_ZYZQ";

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
        return new BroadcastProperties(enabled, alerts, "https://hoyolab.test/", "https://forum.test", List.of("1039"), "https://yostar.test", WUWA_CHANNEL,
                "https://youtube.test/watch", 2, Duration.ofMinutes(30), Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(30), Duration.ofSeconds(1));
    }

    private BroadcastService service(boolean enabled, boolean alerts) {
        return new BroadcastService(client, properties(enabled, alerts), notifier, clock);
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
        BroadcastService service = new BroadcastService(client, new BroadcastProperties(true, true, "ftp://hoyolab.test", " ", List.of("../x"), "javascript:x",
                "UC0Bi5KMcECRVYis5Gb_ZYZQ/../x", "file:///etc/passwd", 2, null, null, null, null, null), notifier, youtube, clock);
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
                new YoutubeFeed.Video("Ic8dDOPKdlE", "Wuthering Waves Version 3.8 Preview Special Broadcast", Instant.parse("2026-10-29T02:25:00Z"), false, null),
                new YoutubeFeed.Video("aaaaaaaaaaa", "Character Showcase | Lynae", Instant.parse("2026-10-28T10:00:00Z"), false, null),
                new YoutubeFeed.Video("nMa_e5ChL6w", "Wuthering Waves Version 3.7 Preview Special Broadcast", Instant.parse("2026-09-17T02:00:00Z"), false, null))));
        return new BroadcastService(client, properties(true, true), notifier, youtube, clock);
    }

    private long watchRequests(String videoId) {
        return requests.stream().filter(("youtube.test/watch?v=" + videoId)::equals).count();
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
    void wuwaOpensAtMostTwoWatchPagesPerRefresh() {
        responder = key -> key.startsWith("youtube.test/watch?v=") ? ENDED : realResponses(key);
        List<YoutubeFeed.Video> videos = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            videos.add(new YoutubeFeed.Video("video00000" + i, "Wuthering Waves Version 3." + (8 - i) + " Preview Special Broadcast",
                    NOW.minus(Duration.ofDays(i)), false, null));
        }
        when(youtube.videos(WUWA_CHANNEL)).thenReturn(Optional.of(videos));
        BroadcastService service = new BroadcastService(client, properties(true, true), notifier, youtube, clock);
        service.tick();
        assertThat(count("youtube.test/watch")).isEqualTo(2);
        Instant ended = Instant.parse("2026-09-19T11:00:12Z");
        // 최근 네 개만 보여 준다
        assertThat(service.list("wuwa").broadcasts()).extracting(Broadcast::startsAt).containsExactly(ended, ended, null, null);
        // 나머지는 다음에 받을 때 두 개씩. 보여 주지 않는 다섯째 영상은 열지 않는다
        now = NOW.plus(Duration.ofMinutes(31));
        service.tick();
        now = NOW.plus(Duration.ofMinutes(62));
        service.tick();
        assertThat(count("youtube.test/watch")).isEqualTo(4);
        assertThat(service.list("wuwa").broadcasts()).extracting(Broadcast::startsAt).containsExactly(ended, ended, ended, ended);
    }

    @Test
    void wuwaKeepsPreviousListWhenFeedFails() {
        BroadcastService service = wuwaService();
        service.tick();
        when(youtube.videos(WUWA_CHANNEL)).thenReturn(Optional.empty());
        now = NOW.plus(Duration.ofMinutes(31));
        service.tick();
        BroadcastList wuwa = service.list("wuwa");
        assertThat(wuwa.stale()).isTrue();
        assertThat(wuwa.checkedAt()).isEqualTo(NOW);
        assertThat(wuwa.broadcasts()).extracting(Broadcast::id).containsExactly("wuwa-3.8", "wuwa-3.7");
    }
}
