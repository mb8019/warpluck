package io.github.mb8019.warpluck.limbus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import io.github.mb8019.warpluck.notify.WalpurgisNotifier;
import io.github.mb8019.warpluck.notify.YoutubeFeed;
import io.github.mb8019.warpluck.notify.YoutubeNotifyProperties;

class LimbusNewsServiceTest {

    private static final String CHANNEL = "UCpqyr6h4RCXCEswHlkSjykA";
    private static final String STEAM = "https://steam.test/news?appid=1973530&count=100&maxlength=0&feeds=steam_community_announcements";
    /** 한국 시간 2026년 10월 29일 오후 3시 */
    private static final Instant NOW = Instant.parse("2026-10-29T06:00:00Z");

    private final YoutubeFeed youtube = mock(YoutubeFeed.class);
    private final WalpurgisNotifier walpurgis = mock(WalpurgisNotifier.class);
    private MockRestServiceServer steam;
    private RestClient steamClient;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        steam = MockRestServiceServer.bindTo(builder).build();
        steamClient = builder.build();
    }

    private static LimbusProperties properties(boolean enabled, boolean alerts) {
        return new LimbusProperties(enabled, alerts, "https://steam.test/news", "https://clan.akamai.steamstatic.com/images/", 1973530, 100,
                Duration.ofMinutes(30), Duration.ofMinutes(5), Duration.ofSeconds(1));
    }

    private LimbusNewsService service(Instant now) {
        return service(now, properties(true, true));
    }

    private LimbusNewsService service(Instant now, LimbusProperties properties) {
        YoutubeNotifyProperties youtubeProperties = new YoutubeNotifyProperties(true, CHANNEL, "limbus,림버스", null,
                "https://youtube.test/feeds/videos.xml", Duration.ofDays(3), Duration.ofSeconds(1), null, null);
        return new LimbusNewsService(steamClient, youtube, youtubeProperties, properties, walpurgis, Clock.fixed(now, ZoneOffset.UTC));
    }

    private static String post(String gid, String title, String date, String contents) {
        return """
                {"gid":"%s","title":"%s","date":%d,"feedname":"steam_community_announcements","contents":"%s"}"""
                .formatted(gid, title, Instant.parse(date).getEpochSecond(), contents);
    }

    private void expectSteam(String... posts) {
        steam.expect(requestTo(STEAM)).andRespond(withSuccess("{\"appnews\":{\"appid\":1973530,\"newsitems\":[" + String.join(",", posts) + "]}}",
                MediaType.APPLICATION_JSON));
    }

    private static YoutubeFeed.Video video(String id, String title, String published, boolean shorts, String description) {
        return new YoutubeFeed.Video(id, title, Instant.parse(published), shorts, description);
    }

    private static final String IMAGE = "[img]{STEAM_CLAN_IMAGE}/43587230/5faf585e033d5242c054fb8a934c6a97c03d5f01.png[/img]";

    /** 실제 공지·영상과 같은 모양 (10월 29일 신규 인격, 정기 업데이트, 지난 9회 발푸밤) */
    private void realisticSources() {
        expectSteam(
                post("1847286114044226", "2026.10.29 (KST) New Identity Preview", "2026-10-26T09:29:12Z", IMAGE),
                post("1847286114044144", "2026, Oct. 29th Scheduled Update Notice", "2026-10-26T08:59:11Z", IMAGE),
                post("1846018067928133", "Notice: Ver. 1.117.0 Known Issues and Hotfix ETA", "2026-10-15T09:00:00Z", "Hello, this is Project Moon."),
                post("1840944183785484", "2026, Aug. 20th Scheduled Update Notice", "2026-08-17T09:00:00Z", ""),
                post("1836506165575499", "2026.07.09 (KST) The 9th Walpurgis Night New Identities & E.G.O Preview", "2026-07-06T09:40:49Z", ""),
                post("1836506165575421", "New Event - The 9th Walpurgis Night", "2026-07-06T09:39:32Z", IMAGE),
                post("1836506165569971", "The 9th Walpurgis Night - PV", "2026-07-03T09:29:59Z", "[previewyoutube=cOiTxnqcNyE;full][/previewyoutube]"));
        when(youtube.videos(CHANNEL)).thenReturn(Optional.of(List.of(
                video("jWYcZpYtdls", "LimbusCompany [000] 바느질의 왕 히스클리프", "2026-10-23T09:00:25Z", false,
                        "2026.10.29 (KST) 신규 인격 특정 추출\n[000] 오트쿠튀르::르루주 바느질의 왕 히스클리프\n[000] 오트쿠튀르::르누아르 3F 방송실 홍루"),
                video("Pj5pABr8u14", "LimbusCompany [000] 바느질의 왕 히스클리프", "2026-10-23T09:00:09Z", true,
                        "2026.10.29 (KST) 신규 인격 특정 추출\n[000] 오트쿠튀르::르루주 바느질의 왕 히스클리프\n[000] 오트쿠튀르::르누아르 3F 방송실 홍루"),
                video("n96UxhK21T4", "[ Limbus Company - OST ] Chapter 10. The Gaze Bearing", "2026-10-23T04:00:11Z", false, "OST"),
                video("dhAKWtAVzsE", "LimbusCompany [TETH] 입주 신고 그레고르", "2026-08-28T09:00:28Z", false,
                        "2026.09.03 (KST) 신규 E.G.O 특정 추출\n[TETH] 입주 신고 그레고르\n\n※ 9월 17일(목) 06시(KST)까지 진행"),
                video("Ruina000001", "Library of Ruina anniversary", "2026-10-24T09:00:00Z", false, "2026.10.30 (KST) 기념 방송"))));
    }

    @Test
    void gathersAnnouncementsVideosScheduleAndWalpurgis() {
        realisticSources();
        LimbusNewsService service = service(NOW);

        service.tick();
        LimbusNews news = service.news();

        steam.verify();
        assertThat(news.checkedAt()).isEqualTo(NOW);
        assertThat(news.stale()).isFalse();
        assertThat(news.announcements()).hasSize(7);
        LimbusNews.Announcement first = news.announcements().getFirst();
        assertThat(first.title()).isEqualTo("2026.10.29 (KST) New Identity Preview");
        assertThat(first.kind()).isEqualTo("extraction");
        assertThat(first.url()).isEqualTo("https://store.steampowered.com/news/app/1973530/view/1847286114044226");
        assertThat(first.image()).isEqualTo("https://clan.akamai.steamstatic.com/images/43587230/5faf585e033d5242c054fb8a934c6a97c03d5f01.png");
        assertThat(news.announcements()).extracting(LimbusNews.Announcement::kind)
                .containsExactly("extraction", "update", "fix", "update", "walpurgis", "walpurgis", "walpurgis");

        // 쇼츠와 다른 게임 영상은 빠진다
        assertThat(news.videos()).extracting(LimbusNews.Video::id).containsExactly("jWYcZpYtdls", "n96UxhK21T4", "dhAKWtAVzsE");
        assertThat(news.videos().getFirst().thumbnail()).isEqualTo("https://i.ytimg.com/vi/jWYcZpYtdls/hqdefault.jpg");

        // 오늘(10월 29일) 신규 인격은 유튜브의 한국어 이름으로, 스팀의 "New Identity Preview"는 겹쳐서 뺀다. 지난 일정은 없다
        assertThat(news.schedule()).extracting(LimbusNews.Schedule::kind).containsExactly("identity", "update");
        LimbusNews.Schedule identity = news.schedule().getFirst();
        assertThat(identity.date()).isEqualTo(LocalDate.of(2026, 10, 29));
        assertThat(identity.names()).containsExactly("[000] 오트쿠튀르::르루주 바느질의 왕 히스클리프", "[000] 오트쿠튀르::르누아르 3F 방송실 홍루");
        assertThat(identity.url()).isEqualTo("https://www.youtube.com/watch?v=jWYcZpYtdls");
        assertThat(news.schedule().get(1).title()).isEqualTo("정기 업데이트");

        LimbusNews.Walpurgis w = news.walpurgis();
        assertThat(w.number()).isEqualTo(9);
        assertThat(w.startDate()).isEqualTo(LocalDate.of(2026, 7, 9));
        assertThat(w.announcedAt()).isEqualTo(Instant.parse("2026-07-03T09:29:59Z"));
        assertThat(w.title()).isEqualTo("New Event - The 9th Walpurgis Night");
        assertThat(w.url()).isEqualTo("https://store.steampowered.com/news/app/1973530/view/1836506165575421");
        assertThat(w.image()).endsWith("/43587230/5faf585e033d5242c054fb8a934c6a97c03d5f01.png");
        assertThat(w.pv()).isEqualTo("https://www.youtube.com/watch?v=cOiTxnqcNyE");
        verify(walpurgis).announce(9, LocalDate.of(2026, 7, 9), Instant.parse("2026-07-03T09:29:59Z"), w.url(), List.of());
    }

    @Test
    void showsUpcomingWalpurgisWithItsNewIdentitiesAndOngoingExtractions() {
        expectSteam(
                post("2000000000000002", "2027.01.08 (KST) The 10th Walpurgis Night New Identities & E.G.O Preview", "2027-01-05T09:00:00Z", IMAGE),
                post("2000000000000001", "The 10th Walpurgis Night - PV", "2027-01-02T09:00:00Z", "[previewyoutube=Walp10PV001;full][/previewyoutube]"),
                post("1836506165575421", "New Event - The 9th Walpurgis Night", "2026-07-06T09:39:32Z", IMAGE));
        when(youtube.videos(CHANNEL)).thenReturn(Optional.of(List.of(
                video("Walp10Id001", "LimbusCompany [000] 발푸 인격", "2027-01-05T09:00:00Z", false,
                        "2027.01.08 (KST) 발푸르기스의 밤 신규 인격 특정 추출\n[000] 새벽 사무소 해결사 파우스트\n[00] 새벽 사무소 그레고르"),
                video("Ego0000001x", "LimbusCompany [HE] 진행 중 E.G.O", "2026-12-24T09:00:00Z", false,
                        "2026.12.31 (KST) 신규 E.G.O 특정 추출\n[HE] 진행 중 E.G.O\n※ 1월 14일(목) 06시(KST)까지 진행"))));
        // 한국 시간 2027년 1월 6일
        LimbusNewsService service = service(Instant.parse("2027-01-06T03:00:00Z"));

        service.tick();
        LimbusNews news = service.news();

        LimbusNews.Walpurgis w = news.walpurgis();
        assertThat(w.number()).isEqualTo(10);
        assertThat(w.startDate()).isEqualTo(LocalDate.of(2027, 1, 8));
        assertThat(w.names()).containsExactly("[000] 새벽 사무소 해결사 파우스트", "[00] 새벽 사무소 그레고르");
        assertThat(w.pv()).isEqualTo("https://www.youtube.com/watch?v=Walp10PV001");
        // 이벤트 공지가 아직 없으면 날짜가 적힌 공지로
        assertThat(w.url()).isEqualTo("https://store.steampowered.com/news/app/1973530/view/2000000000000002");

        // 진행 중인 E.G.O 추출(1월 14일까지) → 발푸밤 시작(1월 8일) 순서. 발푸밤 날의 신규 인격은 한 번만
        assertThat(news.schedule()).extracting(LimbusNews.Schedule::kind).containsExactly("ego", "walpurgis", "walpurgis");
        assertThat(news.schedule().get(0).until()).isEqualTo(Instant.parse("2027-01-13T21:00:00Z"));
        assertThat(news.schedule()).extracting(LimbusNews.Schedule::title)
                .containsExactly("신규 E.G.O 특정 추출", "제10회 발푸르기스의 밤 시작", "발푸르기스의 밤 신규 인격 특정 추출");
        verify(walpurgis).announce(eq(10), eq(LocalDate.of(2027, 1, 8)), eq(Instant.parse("2027-01-02T09:00:00Z")), any(), anyList());
    }

    /** 시험 중에 시각을 옮길 수 있는 시계 */
    private static final class MovingClock extends Clock {
        private Instant now;

        MovingClock(Instant now) {
            this.now = now;
        }

        void set(Instant at) {
            now = at;
        }

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    private LimbusNewsService service(Clock clock) {
        YoutubeNotifyProperties youtubeProperties = new YoutubeNotifyProperties(true, CHANNEL, "limbus,림버스", null,
                "https://youtube.test/feeds/videos.xml", Duration.ofDays(3), Duration.ofSeconds(1), null, null);
        return new LimbusNewsService(steamClient, youtube, youtubeProperties, properties(true, true), walpurgis, clock);
    }

    @Test
    void keepsWhatItHadWhenBothSourcesFail() {
        realisticSources();
        MovingClock clock = new MovingClock(NOW);
        LimbusNewsService service = service(clock);
        service.tick();
        steam.verify();

        // 30분 뒤: 스팀도 유튜브도 받지 못하면 예전 것을 그대로 보여 주고, 받은 때는 그대로 둔다
        steam.reset();
        steam.expect(requestTo(STEAM)).andRespond(withServerError());
        when(youtube.videos(CHANNEL)).thenReturn(Optional.empty());
        clock.set(NOW.plus(Duration.ofMinutes(31)));
        service.tick();
        steam.verify();

        LimbusNews news = service.news();
        assertThat(news.stale()).isTrue();
        assertThat(news.checkedAt()).isEqualTo(NOW);
        assertThat(news.announcements()).hasSize(7);
        assertThat(news.videos()).hasSize(3);
        assertThat(news.walpurgis().number()).isEqualTo(9);
    }

    @Test
    void retriesAStaleSourceOnTheNextCheckAndRefreshesAfterThirtyMinutes() {
        // 처음: 스팀 실패, 유튜브는 받음
        steam.expect(requestTo(STEAM)).andRespond(withServerError());
        when(youtube.videos(CHANNEL)).thenReturn(Optional.of(List.of(video("jWYcZpYtdls", "LimbusCompany x", "2026-10-23T09:00:25Z", false, ""))));
        MovingClock clock = new MovingClock(NOW);
        LimbusNewsService service = service(clock);
        service.tick();
        assertThat(service.news().stale()).isTrue();
        assertThat(service.news().checkedAt()).isEqualTo(NOW);
        assertThat(service.news().videos()).hasSize(1);
        steam.verify();

        // 다음 확인(5분 뒤): 못 받은 곳이 있었으므로 다시 받는다
        steam.reset();
        realisticSources();
        clock.set(NOW.plus(Duration.ofMinutes(5)));
        service.tick();
        steam.verify();
        assertThat(service.news().stale()).isFalse();
        assertThat(service.news().announcements()).hasSize(7);

        // 그 뒤 30분 안에는 받지 않고, 30분이 지나면 받는다
        steam.reset();
        clock.set(NOW.plus(Duration.ofMinutes(20)));
        service.tick();
        steam.verify();
        expectSteam();
        clock.set(NOW.plus(Duration.ofMinutes(36)));
        service.tick();
        steam.verify();
        assertThat(service.news().announcements()).isEmpty();
    }

    @Test
    void staysQuietWhenTurnedOffAndDoesNotAlertWithoutPermission() {
        LimbusNewsService off = service(NOW, properties(false, true));
        off.tick();
        steam.verify();
        assertThat(off.news().checkedAt()).isNull();
        assertThat(off.news().announcements()).isEmpty();
        assertThat(off.news().walpurgis()).isNull();

        realisticSources();
        LimbusNewsService noAlerts = service(NOW, properties(true, false));
        noAlerts.tick();
        assertThat(noAlerts.news().walpurgis()).isNotNull();
        verify(walpurgis, never()).announce(anyInt(), any(), any(), any(), anyList());
    }

    @Test
    void handlesJunkFromSteamAndAnEmptyChannel() {
        steam.expect(ExpectedCount.once(), requestTo(STEAM)).andRespond(withSuccess("<html>not json</html>", MediaType.TEXT_HTML));
        when(youtube.videos(CHANNEL)).thenReturn(Optional.empty());
        LimbusNewsService service = service(NOW);

        service.tick();

        LimbusNews news = service.news();
        assertThat(news.checkedAt()).isNull();
        assertThat(news.stale()).isTrue();
        assertThat(news.walpurgis()).isNull();
        assertThat(news.schedule()).isEmpty();
        verify(walpurgis, never()).announce(anyInt(), any(), any(), any(), anyList());
    }
}
