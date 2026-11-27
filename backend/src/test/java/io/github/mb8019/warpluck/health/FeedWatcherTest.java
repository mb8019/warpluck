package io.github.mb8019.warpluck.health;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withNoContent;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import io.github.mb8019.warpluck.notify.CodeNotifyProperties;
import io.github.mb8019.warpluck.notify.FeedAlertProperties;
import io.github.mb8019.warpluck.notify.FeedOutageNotifier;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(OutputCaptureExtension.class)
class FeedWatcherTest {

    private static final String WEBHOOK = "https://discord.test/api/webhooks/123/SECRET-TOKEN-xyz";
    private static final String ADMIN_WEBHOOK = "https://discord.test/api/webhooks/999/ADMIN-SECRET-abc";
    /** 한국 시간 2026년 11월 27일(금) 오후 3시 10분 */
    private static final Instant START = Instant.parse("2026-11-27T06:10:00Z");
    private static final Instant CHECKED = Instant.parse("2026-11-27T05:40:00Z");

    private final List<String> bodies = new ArrayList<>();
    private final FeedHealth health = mock(FeedHealth.class);
    private FeedOutages outages;
    private MockRestServiceServer discord;
    private RestClient client;

    @BeforeEach
    void setUp() throws IOException {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                "jdbc:h2:mem:feeds-" + UUID.randomUUID() + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "");
        JdbcClient jdbc = JdbcClient.create(dataSource);
        // 실제 마이그레이션 SQL로 표를 만든다
        jdbc.sql(Files.readString(Path.of("src/main/resources/db/migration/V11__feed_outage.sql"), StandardCharsets.UTF_8)).update();
        outages = new FeedOutages(jdbc);
        RestClient.Builder builder = RestClient.builder();
        discord = MockRestServiceServer.bindTo(builder).build();
        client = builder.build();
    }

    private FeedWatcher watcher(Instant now) {
        return watcher(now, WEBHOOK, new FeedAlertProperties(true, null, Duration.ofHours(12), Duration.ofMinutes(10)));
    }

    private FeedWatcher watcher(Instant now, String webhook, FeedAlertProperties properties) {
        CodeNotifyProperties notify = new CodeNotifyProperties(webhook, "starrail=1489852486943506533", null, "0 0/30 9-23 * * *", "Asia/Seoul",
                Duration.ofSeconds(1), null);
        return new FeedWatcher(health, outages, new FeedOutageNotifier(client, notify, properties), Clock.fixed(now, ZoneOffset.UTC));
    }

    private void expectPost(String url) {
        discord.expect(requestTo(url)).andExpect(request -> bodies.add(((MockClientHttpRequest) request).getBodyAsString()))
                .andRespond(withNoContent());
    }

    private JsonNode body(int index) {
        return JsonMapper.shared().readTree(bodies.get(index));
    }

    private static FeedStatus.Feed ok(String id, String label) {
        return new FeedStatus.Feed(id, label, true, CHECKED, false, null);
    }

    private static FeedStatus.Feed stale(String id, String label) {
        return new FeedStatus.Feed(id, label, true, CHECKED, true, null);
    }

    private static FeedStatus.Feed never(String id, String label) {
        return new FeedStatus.Feed(id, label, true, null, false, null);
    }

    private static FeedStatus.Feed off(String id, String label) {
        return new FeedStatus.Feed(id, label, false, null, false, null);
    }

    private void feeds(FeedStatus.Feed... feeds) {
        when(health.feeds()).thenReturn(List.of(feeds));
    }

    @Test
    void healthyFeedsAreOnlyReported() {
        feeds(ok("codes-genshin", "원신 리딤코드"), off("ggst-news", "길티기어 새소식"));
        FeedWatcher watcher = watcher(START);
        assertThat(watcher.latest().feeds()).isEmpty();
        assertThat(watcher.latest().generatedAt()).isNull();

        FeedStatus status = watcher.check();

        assertThat(status.generatedAt()).isEqualTo(START);
        assertThat(status.feeds()).extracting(FeedStatus.Feed::id, FeedStatus.Feed::failing, FeedStatus.Feed::downSince)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("codes-genshin", false, null), org.assertj.core.groups.Tuple.tuple("ggst-news", false, null));
        assertThat(watcher.latest()).isSameAs(status);
        assertThat(outages.all()).isEmpty();
        discord.verify();
    }

    @Test
    void announcesOnceAfterTwelveHoursAndAgainWhenItComesBack() {
        feeds(stale("codes-genshin", "원신 리딤코드"), never("broadcasts-wuwa", "명조 특별방송"), ok("codes-wuwa", "명조 리딤코드"));
        // 처음 본 때를 적고, 상태에 언제부터인지 붙인다
        FeedStatus first = watcher(START).check();
        assertThat(first.feeds()).extracting(FeedStatus.Feed::id, FeedStatus.Feed::downSince).containsExactly(
                org.assertj.core.groups.Tuple.tuple("codes-genshin", START), org.assertj.core.groups.Tuple.tuple("broadcasts-wuwa", START),
                org.assertj.core.groups.Tuple.tuple("codes-wuwa", null));
        // 12시간이 되기 전에는 조용하다 (11시간 50분 뒤 = 다음 날 오전 3시: 밤이기도 하다)
        watcher(START.plus(Duration.ofHours(6))).check();
        watcher(START.plus(Duration.ofMinutes(710))).check();
        discord.verify();

        // 12시간이 넘었지만 밤(오전 3시 10분)에는 보내지 않고, 아침 9시가 지나 처음 볼 때 보낸다
        watcher(START.plus(Duration.ofHours(12))).check();
        discord.verify();
        Instant morning = Instant.parse("2026-11-28T00:05:00Z");
        expectPost(WEBHOOK);
        watcher(morning).check();
        discord.verify();
        JsonNode body = body(0);
        assertThat(body.path("username").asString()).isEqualTo("워프럭");
        // 운영 알림이라 역할을 부르지 않는다
        assertThat(body.path("content").asString()).isEqualTo("워프럭 서버가 받아 오지 못하는 목록이 있어요");
        assertThat(body.path("allowed_mentions").path("parse").isEmpty()).isTrue();
        assertThat(body.path("allowed_mentions").has("roles")).isFalse();
        JsonNode embed = body.path("embeds").get(0);
        assertThat(embed.path("title").asString()).isEqualTo("목록을 받지 못하고 있어요");
        assertThat(embed.path("description").asString()).isEqualTo("**원신 리딤코드** · 11월 27일(금) 오후 3:10부터 (17시간째)\n"
                + "**명조 특별방송** · 11월 27일(금) 오후 3:10부터 (17시간째)\n\n"
                + "화면에는 예전에 받은 목록이 보이고, 새 소식 알림이 늦어질 수 있어요. 다시 받기 시작하면 알려 드려요.");
        discord.reset();

        // 같은 장애는 다시 알리지 않는다 (서버를 다시 켜도: 기록이 DB에 있다)
        watcher(morning.plus(Duration.ofHours(5))).check();
        discord.verify();
        assertThat(outages.all().get("codes-genshin").alertedAt()).isEqualTo(morning);

        // 하나만 돌아오면 그것만 알리고, 나머지는 계속 못 받는 중
        feeds(ok("codes-genshin", "원신 리딤코드"), never("broadcasts-wuwa", "명조 특별방송"), ok("codes-wuwa", "명조 리딤코드"));
        expectPost(WEBHOOK);
        FeedStatus later = watcher(morning.plus(Duration.ofHours(6))).check();
        discord.verify();
        assertThat(body(1).path("content").asString()).isEqualTo("다시 받기 시작했어요: 원신 리딤코드");
        assertThat(body(1).has("embeds")).isFalse();
        assertThat(outages.all()).containsOnlyKeys("broadcasts-wuwa");
        assertThat(later.feeds()).extracting(FeedStatus.Feed::id, FeedStatus.Feed::downSince).contains(
                org.assertj.core.groups.Tuple.tuple("codes-genshin", null), org.assertj.core.groups.Tuple.tuple("broadcasts-wuwa", START));
        discord.reset();

        // 다시 끊기면 새 장애로 처음부터 센다
        feeds(stale("codes-genshin", "원신 리딤코드"), never("broadcasts-wuwa", "명조 특별방송"));
        Instant again = morning.plus(Duration.ofHours(7));
        watcher(again).check();
        watcher(again.plus(Duration.ofHours(11))).check();
        discord.verify();
        assertThat(outages.all().get("codes-genshin")).isEqualTo(new FeedOutages.Outage(again, null));
    }

    @Test
    void aShortBlipIsForgottenWithoutAWord() {
        feeds(stale("limbus-news", "림버스 컴퍼니 소식"));
        watcher(START).check();
        assertThat(outages.all()).containsOnlyKeys("limbus-news");
        feeds(ok("limbus-news", "림버스 컴퍼니 소식"));
        watcher(START.plus(Duration.ofHours(3))).check();
        assertThat(outages.all()).isEmpty();
        // 그 뒤 다시 끊겨도 앞의 시간은 더하지 않는다
        feeds(stale("limbus-news", "림버스 컴퍼니 소식"));
        watcher(START.plus(Duration.ofHours(4))).check();
        watcher(START.plus(Duration.ofHours(13))).check();
        discord.verify();
    }

    @Test
    void aFeatureTurnedOffIsNotAnOutageAndEndsOneQuietly() {
        // 꺼 둔 기능은 받은 적이 없어도 못 받는 것이 아니다
        feeds(off("ggst-news", "길티기어 새소식"), stale("starrail-endgame", "스타레일 고난이도 일정"));
        watcher(START).check();
        assertThat(outages.all()).containsOnlyKeys("starrail-endgame");
        Instant day = Instant.parse("2026-11-28T03:00:00Z");
        expectPost(WEBHOOK);
        watcher(day).check();
        discord.verify();
        discord.reset();
        // 알린 뒤에 그 기능을 끄거나 목록이 없어지면 "다시 받기 시작했어요" 없이 지운다
        feeds(off("ggst-news", "길티기어 새소식"), off("starrail-endgame", "스타레일 고난이도 일정"));
        watcher(day.plus(Duration.ofHours(1))).check();
        discord.verify();
        assertThat(outages.all()).isEmpty();
    }

    @Test
    void aRefusedMessageIsSentAgainNextTime(CapturedOutput output) {
        feeds(stale("codes-zzz", "젠레스 리딤코드"));
        watcher(START).check();
        Instant day = Instant.parse("2026-11-28T03:00:00Z");
        discord.expect(requestTo(WEBHOOK)).andRespond(withServerError());
        watcher(day).check();
        discord.verify();
        assertThat(outages.all().get("codes-zzz").alertedAt()).isNull();
        discord.reset();
        expectPost(WEBHOOK);
        watcher(day.plus(Duration.ofMinutes(10))).check();
        discord.verify();
        discord.reset();

        // 돌아왔다는 글도 받지 못하면 기록을 남겨 두고 다음에 다시 보낸다
        feeds(ok("codes-zzz", "젠레스 리딤코드"));
        discord.expect(requestTo(WEBHOOK)).andRespond(withServerError());
        watcher(day.plus(Duration.ofHours(1))).check();
        discord.verify();
        assertThat(outages.all()).containsOnlyKeys("codes-zzz");
        discord.reset();
        expectPost(WEBHOOK);
        watcher(day.plus(Duration.ofMinutes(70))).check();
        discord.verify();
        assertThat(outages.all()).isEmpty();
        // 웹후크 주소(비밀값)는 로그에 남기지 않는다
        assertThat(output.getAll()).doesNotContain("SECRET-TOKEN").doesNotContain("discord.test");
    }

    @Test
    void anAdminWebhookGetsTheseAlertsInsteadOfTheMainChannel() {
        FeedAlertProperties properties = new FeedAlertProperties(true, " " + ADMIN_WEBHOOK + " ", Duration.ofHours(2), Duration.ofMinutes(10));
        feeds(stale("codes-bluearchive", "블루 아카이브 쿠폰"));
        watcher(START, WEBHOOK, properties).check();
        expectPost(ADMIN_WEBHOOK);
        watcher(START.plus(Duration.ofHours(2)), WEBHOOK, properties).check();
        discord.verify();
        assertThat(body(0).path("embeds").get(0).path("description").asString()).startsWith("**블루 아카이브 쿠폰** · 11월 27일(금) 오후 3:10부터 (2시간째)");
        discord.reset();
        // 리딤코드 알림 웹후크가 없어도 관리자 웹후크만으로 보낸다
        feeds(ok("codes-bluearchive", "블루 아카이브 쿠폰"));
        expectPost(ADMIN_WEBHOOK);
        watcher(START.plus(Duration.ofHours(3)), null, properties).check();
        discord.verify();
        assertThat(body(1).path("content").asString()).isEqualTo("다시 받기 시작했어요: 블루 아카이브 쿠폰");
    }

    @Test
    void withAlertsOffOrNoWebhookItStillKeepsTrack() {
        feeds(stale("codes-starrail", "스타레일 리딤코드"));
        FeedAlertProperties offProperties = new FeedAlertProperties(false, null, Duration.ofHours(12), Duration.ofMinutes(10));
        watcher(START, WEBHOOK, offProperties).check();
        FeedStatus status = watcher(START.plus(Duration.ofDays(2)), WEBHOOK, offProperties).check();
        assertThat(status.feeds()).singleElement().satisfies(feed -> assertThat(feed.downSince()).isEqualTo(START));
        watcher(START.plus(Duration.ofDays(2)), " ", new FeedAlertProperties(true, "not a url", Duration.ofHours(12), Duration.ofMinutes(10))).check();
        discord.verify();
        assertThat(outages.all().get("codes-starrail")).isEqualTo(new FeedOutages.Outage(START, null));
        // 나중에 알림을 켜면 그때 알린다 (오래 못 받고 있으니까)
        expectPost(WEBHOOK);
        watcher(START.plus(Duration.ofDays(2)).plus(Duration.ofMinutes(10))).check();
        discord.verify();
        assertThat(body(0).path("embeds").get(0).path("description").asString()).contains("(2일째)");
    }

    @Test
    void aFailingCheckDoesNotStopTheTaskAndItRunsEveryTenMinutes(CapturedOutput output) {
        when(health.feeds()).thenThrow(new IllegalStateException("https://secret.example/token"));
        FeedWatcher watcher = watcher(START);
        watcher.scheduled();
        assertThat(output.getAll()).contains("feed check failed: IllegalStateException").doesNotContain("secret.example");

        ScheduledTaskRegistrar registrar = new ScheduledTaskRegistrar();
        watcher.configureTasks(registrar);
        assertThat(registrar.getFixedDelayTaskList()).singleElement().satisfies(task -> {
            assertThat(task.getIntervalDuration()).isEqualTo(Duration.ofMinutes(10));
            assertThat(task.getInitialDelayDuration()).isEqualTo(FeedWatcher.WARM_UP);
        });
        // 잘못된 설정값은 기본값으로
        FeedAlertProperties odd = new FeedAlertProperties(true, null, Duration.ZERO, Duration.ofSeconds(5));
        assertThat(odd.after()).isEqualTo(Duration.ofHours(12));
        assertThat(odd.checkEvery()).isEqualTo(Duration.ofMinutes(10));
    }
}
