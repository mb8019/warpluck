package io.github.mb8019.warpluck.ggst;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class GgstNewsServiceTest {

    private static final String STEAM = "https://steam.test/news";
    private static final String URL = STEAM + "?appid=1384160&count=30&maxlength=0&feeds=steam_community_announcements";
    private static final Instant NOW = Instant.parse("2026-11-04T04:00:00Z");

    private MockRestServiceServer server;
    private RestClient client;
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

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = builder.build();
    }

    private GgstNewsService service(boolean enabled) {
        return new GgstNewsService(client, new GgstNewsProperties(enabled, STEAM, "https://clan.akamai.steamstatic.com/images/", 1384160, 30,
                Duration.ofMinutes(30), Duration.ofMinutes(5), Duration.ofSeconds(1)), clock);
    }

    /** 2026-11-04에 받은 실제 스팀 공지 15개 (본문은 앞부분만) */
    private static String fixture() throws IOException {
        return Files.readString(Path.of("src/test/resources/ggst/steam-news.json"), StandardCharsets.UTF_8);
    }

    @Test
    void collectsOfficialAnnouncementsNewestFirstWithKinds() throws IOException {
        server.expect(requestTo(URL)).andRespond(withSuccess(fixture(), MediaType.APPLICATION_JSON));
        GgstNewsService service = service(true);
        service.tick();
        server.verify();

        GgstNews news = service.news();
        assertThat(news.checkedAt()).isEqualTo(NOW);
        assertThat(news.stale()).isFalse();
        assertThat(news.announcements()).hasSize(GgstNewsService.SHOWN);
        assertThat(news.announcements()).extracting(GgstNews.Announcement::title, GgstNews.Announcement::kind).containsExactly(
                tuple("GGST 5th Anniversary Character Matchup Theme Song Final Vote Results Announced!", "event"),
                tuple("20th Developer’s Backyard (Development Column) Now Available 編集中", "column"),
                tuple("Blazing Pass Duel 3: Steal the Spotlight, Launches!", "event"),
                tuple("[Ver. 2.03] Patch Notes (September 24, 2026)", "patch"),
                tuple("The 2026 Guilty Gear -Strive- Grand Survey is Now Open!", "event"),
                tuple("Server Maintenance Notice (July 22–23, 2026)", "issue"),
                tuple("GGST Season5 DLC Character #2 \"Robo-Ky\" Available Now!", "character"),
                tuple("Blazing Pass Duel 2: Ennui Protocol, Launches!", "event"),
                tuple("Robo-Ky Starter Guide Out Now!", "character"),
                tuple("GGST Season5 DLC Character #2 \"Robo-Ky\" Trailer Released!", "video"),
                tuple("GUILTY GEAR -STRIVE- Surpasses 4 Million Players Worldwide!", "notice"),
                tuple("Ranked Match Phase 4 is LIVE!", "event"),
                tuple("Regarding Server Maintenance for Ranked Matchmaking Improvements (May 26, 2026)", "issue"),
                tuple("Blazing Pass, Duel 1: Reignited, Launches!", "event"),
                tuple("[Ver.2.01] Regarding Currently Confirmed Issues (5/14/2026)", "issue"));
        GgstNews.Announcement first = news.announcements().getFirst();
        assertThat(first.id()).isEqualTo("1847920302233761");
        assertThat(first.publishedAt()).isEqualTo("2026-10-29T07:17:27Z");
        assertThat(first.url()).isEqualTo("https://store.steampowered.com/news/app/1384160/view/1847920302233761");
        // 새 스팀 편집기의 [img src="…"] 그림, BBCode를 지운 본문 앞부분
        assertThat(first.image()).isEqualTo("https://clan.akamai.steamstatic.com/images/39827373/e0710df7ce94494a0f6f716e3841d10e5e9da8e5.png");
        assertThat(first.summary()).startsWith("hank you to all players worldwide for participating in the Guilty Gear -Strive- 5th Anniversary")
                .doesNotContain("[").doesNotContain("{STEAM_CLAN_IMAGE}").endsWith("…");
        assertThat(first.summary().length()).isLessThanOrEqualTo(GgstNewsService.SUMMARY + 1);
    }

    @Test
    void sortsOtherTitlesIntoKinds() {
        assertThat(GgstNewsService.kind("Update Patch 2.01 (May 13, 2026)")).isEqualTo("patch");
        assertThat(GgstNewsService.kind("Jam Kuradoberi joins the roster today(4/9)!")).isEqualTo("character");
        assertThat(GgstNewsService.kind("『GUILTY GEAR -STRIVE-』Ver. 2.00 Announcement Trailer")).isEqualTo("video");
        assertThat(GgstNewsService.kind("Guilty Gear -Strive- 2.0 Starter Edition Launch Sale Ongoing!")).isEqualTo("event");
        assertThat(GgstNewsService.kind("Notice Regarding Potential Connection Errors Starting October 1, 2025")).isEqualTo("issue");
        assertThat(GgstNewsService.kind("Notice Regarding a Bundle Currently Displayed on the Steam Store")).isEqualTo("notice");
        assertThat(GgstNewsService.kind("Here comes Daredevil... Nagoriyuki plushie and Sol Badguy vinyl figure arrives!")).isEqualTo("notice");
    }

    @Test
    void reusesWhatItHasUntilRefreshAndPicksUpNewPostsAfter() throws IOException {
        server.expect(ExpectedCount.once(), requestTo(URL)).andRespond(withSuccess(fixture(), MediaType.APPLICATION_JSON));
        GgstNewsService service = service(true);
        service.tick();
        now = NOW.plus(Duration.ofMinutes(29));
        service.tick();
        server.verify();

        // 30분 뒤: 새 공지가 올라왔으면 맨 위에 들어온다
        server.reset();
        String newer = fixture().replaceFirst("\\{\"gid\":\"1847920302233761\"",
                "{\"gid\":\"1849000000000001\",\"title\":\"Update Patch 2.04 (November 5, 2026)\",\"date\":1793851200,"
                        + "\"contents\":\"[p]Fixes.[/p]\"},{\"gid\":\"1847920302233761\"");
        server.expect(requestTo(URL)).andRespond(withSuccess(newer, MediaType.APPLICATION_JSON));
        now = NOW.plus(Duration.ofMinutes(30));
        service.tick();
        server.verify();
        GgstNews.Announcement top = service.news().announcements().getFirst();
        assertThat(top.title()).isEqualTo("Update Patch 2.04 (November 5, 2026)");
        assertThat(top.kind()).isEqualTo("patch");
        assertThat(top.summary()).isEqualTo("Fixes.");
        assertThat(top.image()).isNull();
    }

    @Test
    void keepsTheOldListWhenSteamFailsAndRetriesOnTheNextCheck() throws IOException {
        server.expect(requestTo(URL)).andRespond(withSuccess(fixture(), MediaType.APPLICATION_JSON));
        GgstNewsService service = service(true);
        service.tick();
        server.reset();

        server.expect(requestTo(URL)).andRespond(withServerError());
        now = NOW.plus(Duration.ofMinutes(31));
        service.tick();
        GgstNews news = service.news();
        assertThat(news.stale()).isTrue();
        assertThat(news.checkedAt()).isEqualTo(NOW);
        assertThat(news.announcements()).hasSize(GgstNewsService.SHOWN);

        server.verify();

        // 다음 확인(5분 뒤)에 다시 해 본다
        server.reset();
        server.expect(requestTo(URL)).andRespond(withSuccess(fixture(), MediaType.APPLICATION_JSON));
        now = now.plus(Duration.ofMinutes(5));
        service.tick();
        server.verify();
        assertThat(service.news().stale()).isFalse();
    }

    @Test
    void survivesOddAnswers() {
        server.expect(requestTo(URL)).andRespond(withSuccess("{\"appnews\":{}}", MediaType.APPLICATION_JSON));
        GgstNewsService service = service(true);
        service.scheduled();
        assertThat(service.news().announcements()).isEmpty();
        assertThat(service.news().checkedAt()).isNull();
        // 한 번도 받지 못했을 때는 "예전 것"이 아니다
        assertThat(service.news().stale()).isFalse();
        server.verify();
    }

    @Test
    void doesNothingWhenTurnedOff() {
        GgstNewsService service = service(false);
        service.tick();
        ScheduledTaskRegistrar registrar = new ScheduledTaskRegistrar();
        service.configureTasks(registrar);
        assertThat(registrar.getFixedDelayTaskList()).isEmpty();
        server.verify();

        ScheduledTaskRegistrar on = new ScheduledTaskRegistrar();
        service(true).configureTasks(on);
        assertThat(on.getFixedDelayTaskList()).hasSize(1);
    }
}
