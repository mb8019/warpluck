package io.github.mb8019.warpluck.notify;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withNoContent;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(OutputCaptureExtension.class)
class WalpurgisNotifierTest {

    private static final String WEBHOOK = "https://discord.test/api/webhooks/123/SECRET-TOKEN-xyz";
    private static final String ROLE = "1489852486943506533";
    private static final String URL = "https://store.steampowered.com/news/app/1973530/view/2000000000000002";
    /** 한국 시간 2027년 1월 5일 오후 6시 */
    private static final Instant EVENING = Instant.parse("2027-01-05T09:00:00Z");

    private final List<String> bodies = new ArrayList<>();
    private NotifiedNews notified;
    private MockRestServiceServer discord;
    private RestClient client;

    @BeforeEach
    void setUp() throws IOException {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                "jdbc:h2:mem:news-" + UUID.randomUUID() + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "");
        JdbcClient jdbc = JdbcClient.create(dataSource);
        // 실제 마이그레이션 SQL로 표를 만든다
        jdbc.sql(Files.readString(Path.of("src/main/resources/db/migration/V9__notified_news.sql"), StandardCharsets.UTF_8)).update();
        notified = new NotifiedNews(jdbc);
        RestClient.Builder builder = RestClient.builder();
        discord = MockRestServiceServer.bindTo(builder).build();
        client = builder.build();
    }

    private WalpurgisNotifier notifier(String roles, Instant now) {
        return notifier(WEBHOOK, roles, now);
    }

    private WalpurgisNotifier notifier(String webhook, String roles, Instant now) {
        return new WalpurgisNotifier(notified, client,
                new CodeNotifyProperties(webhook, roles, null, "0 0 9-23 * * *", "Asia/Seoul", Duration.ofSeconds(1), null), Clock.fixed(now, ZoneOffset.UTC));
    }

    private void expectPost() {
        discord.expect(requestTo(WEBHOOK)).andExpect(request -> bodies.add(((MockClientHttpRequest) request).getBodyAsString()))
                .andRespond(withNoContent());
    }

    /** 처음 켤 때: 지난 9회를 기억만 한다 */
    private void seedNinth() {
        assertThat(notifier("limbus=" + ROLE, EVENING).announce(9, LocalDate.of(2026, 7, 9), Instant.parse("2026-07-03T09:29:59Z"), URL, List.of()))
                .isFalse();
    }

    @Test
    void remembersTheCurrentWalpurgisOnTheFirstLookThenAnnouncesTheNextOnce(CapturedOutput output) {
        seedNinth();
        discord.verify();
        assertThat(output.getAll()).contains("remembered the 9th walpurgis night");

        expectPost();
        boolean sent = notifier("limbus=<@&" + ROLE + ">", EVENING).announce(10, LocalDate.of(2027, 1, 8), Instant.parse("2027-01-02T09:00:00Z"),
                URL, List.of("[000] 새벽 사무소 해결사 파우스트", "[00] 새벽 사무소 그레고르"));

        assertThat(sent).isTrue();
        discord.verify();
        JsonNode body = JsonMapper.shared().readTree(bodies.getFirst());
        assertThat(body.path("username").asString()).isEqualTo("워프럭");
        assertThat(body.path("content").asString()).isEqualTo("<@&" + ROLE + "> 림버스 컴퍼니 제10회 발푸르기스의 밤 공지가 올라왔어요 (1월 8일(금) 시작)\n"
                + "신규: \\[000\\] 새벽 사무소 해결사 파우스트 · \\[00\\] 새벽 사무소 그레고르\n" + URL);
        assertThat(body.path("allowed_mentions").path("roles")).singleElement().satisfies(role -> assertThat(role.asString()).isEqualTo(ROLE));
        assertThat(body.path("allowed_mentions").path("parse").isEmpty()).isTrue();

        // 같은 회차는 다시 보내지 않는다 (서버를 다시 켜도)
        discord.reset();
        assertThat(notifier("limbus=" + ROLE, EVENING.plus(Duration.ofHours(1))).announce(10, LocalDate.of(2027, 1, 8), null, URL, List.of()))
                .isFalse();
        discord.verify();
    }

    @Test
    void waitsForMorningAndSkipsOldWalpurgis() {
        seedNinth();
        // 한국 시간 새벽 3시: 보내지 않고 기억도 하지 않는다
        Instant night = Instant.parse("2027-01-04T18:00:00Z");
        assertThat(notifier(null, night).announce(10, null, Instant.parse("2027-01-04T17:00:00Z"), URL, List.of())).isFalse();
        discord.verify();
        // 아침 9시가 지나면 보낸다 (시작일을 모르면 날짜 없이)
        expectPost();
        assertThat(notifier(null, Instant.parse("2027-01-05T00:30:00Z")).announce(10, null, Instant.parse("2027-01-04T17:00:00Z"), URL, List.of()))
                .isTrue();
        assertThat(JsonMapper.shared().readTree(bodies.getFirst()).path("content").asString())
                .isEqualTo("림버스 컴퍼니 제10회 발푸르기스의 밤 공지가 올라왔어요\n" + URL);
        assertThat(JsonMapper.shared().readTree(bodies.getFirst()).path("allowed_mentions").has("roles")).isFalse();

        // 공지된 지 2주가 지난 회차는 알리지 않고 기억만 한다
        discord.reset();
        assertThat(notifier(null, EVENING).announce(11, null, EVENING.minus(Duration.ofDays(15)), URL, List.of())).isFalse();
        discord.verify();
        assertThat(notified.seen(WalpurgisNotifier.SOURCE)).contains("walpurgis-11");
    }

    @Test
    void triesAgainWhenDiscordDoesNotTakeItAndNeverLogsTheWebhook(CapturedOutput output) {
        seedNinth();
        discord.expect(requestTo(WEBHOOK)).andRespond(withServerError());
        assertThat(notifier(null, EVENING).announce(10, null, EVENING, URL, List.of())).isFalse();
        discord.verify();
        discord.reset();
        discord.expect(requestTo(WEBHOOK)).andRespond(withStatus(HttpStatus.MOVED_PERMANENTLY));
        assertThat(notifier(null, EVENING).announce(10, null, EVENING, URL, List.of())).isFalse();
        discord.verify();
        assertThat(notified.seen(WalpurgisNotifier.SOURCE)).doesNotContain("walpurgis-10");

        discord.reset();
        expectPost();
        assertThat(notifier(null, EVENING).announce(10, null, EVENING, URL, List.of())).isTrue();
        assertThat(output.getAll()).contains("discord webhook refused the notification: 500").doesNotContain("SECRET-TOKEN");
    }

    @Test
    void doesNothingWithoutAWebhookAndDropsOddLinks() {
        assertThat(notifier("", null, EVENING).announce(9, null, EVENING, URL, List.of())).isFalse();
        assertThat(notified.seen(WalpurgisNotifier.SOURCE)).isEmpty();
        discord.verify();

        seedNinth();
        expectPost();
        notifier(null, EVENING).announce(10, null, EVENING, "javascript:alert(1)", List.of("@everyone **x**"));
        String content = JsonMapper.shared().readTree(bodies.getFirst()).path("content").asString();
        assertThat(content).isEqualTo("림버스 컴퍼니 제10회 발푸르기스의 밤 공지가 올라왔어요\n신규: @everyone \\*\\*x\\*\\*");
    }
}
