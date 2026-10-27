package io.github.mb8019.warpluck.notify;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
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
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import io.github.mb8019.warpluck.bluearchive.BlueArchiveCouponService;
import io.github.mb8019.warpluck.codes.RedeemCodeService;
import io.github.mb8019.warpluck.codes.RedeemCodes;
import io.github.mb8019.warpluck.game.Game;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(OutputCaptureExtension.class)
class CodeNotifierTest {

    /** 테스트용 가짜 웹후크 주소. 로그에 이 주소(토큰)가 나오면 안 된다 */
    private static final String WEBHOOK = "https://discord.test/api/webhooks/123/SECRET-TOKEN-xyz";
    private static final Instant CHECKED = Instant.parse("2026-10-27T23:50:00Z");

    private final RedeemCodeService redeemCodes = mock(RedeemCodeService.class);
    private final BlueArchiveCouponService coupons = mock(BlueArchiveCouponService.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-10-28T00:00:00Z"), ZoneOffset.UTC);
    private final List<String> bodies = new ArrayList<>();
    private NotifiedCodes notified;
    private MockRestServiceServer server;
    private RestClient restClient;

    @BeforeEach
    void setUp() throws IOException {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                "jdbc:h2:mem:notify-" + UUID.randomUUID() + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "");
        JdbcClient jdbc = JdbcClient.create(dataSource);
        // 실제 마이그레이션 SQL로 표를 만든다
        jdbc.sql(Files.readString(Path.of("src/main/resources/db/migration/V6__notified_code.sql"), StandardCharsets.UTF_8)).update();
        notified = new NotifiedCodes(jdbc);
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        restClient = builder.build();
        for (Game game : Game.values()) {
            when(redeemCodes.codes(game)).thenReturn(list(game.slug(), List.of()));
        }
        when(coupons.codes()).thenReturn(list("bluearchive", List.of()));
    }

    private CodeNotifier notifier(String webhook) {
        return notifier(webhook, null);
    }

    private CodeNotifier notifier(String webhook, String roles) {
        return notifier(webhook, roles, "0 0 9 * * *", "Asia/Seoul", Duration.ZERO);
    }

    private CodeNotifier notifier(String webhook, String roles, String cron, String zone, Duration pause) {
        return new CodeNotifier(redeemCodes, coupons, notified, restClient,
                new CodeNotifyProperties(webhook, roles, "https://warpluck.example.com/", cron, zone, Duration.ofSeconds(1)), clock, pause);
    }

    private static RedeemCodes list(String game, List<RedeemCodes.Code> codes) {
        return new RedeemCodes(game, true, codes, CHECKED, false);
    }

    private void expectPosts(int count) {
        server.expect(ExpectedCount.times(count), requestTo(WEBHOOK))
                .andExpect(method(HttpMethod.POST))
                // 길이를 정해서 보낸다 (chunked로 보내면 받는 쪽에 따라 빈 본문이 된다)
                .andExpect(request -> assertThat(request.getHeaders().getContentLength())
                        .isEqualTo(((MockClientHttpRequest) request).getBodyAsBytes().length).isPositive())
                .andExpect(request -> bodies.add(((MockClientHttpRequest) request).getBodyAsString()))
                .andRespond(withNoContent());
    }

    private static JsonNode json(String body) {
        return JsonMapper.shared().readTree(body);
    }

    /** 원신·젠레스·명조·블아에 코드 하나씩, 스타레일은 목록을 받지 못한 상태 */
    private void someCodes() {
        when(redeemCodes.codes(Game.GENSHIN)).thenReturn(list("genshin", List.of(
                new RedeemCodes.Code("GENSHINGIFT", List.of("원석 60개", "모라 10000"), "https://genshin.hoyoverse.com/en/gift?code=GENSHINGIFT", null))));
        when(redeemCodes.codes(Game.STAR_RAIL)).thenReturn(new RedeemCodes("starrail", true, List.of(), null, false));
        when(redeemCodes.codes(Game.ZZZ)).thenReturn(list("zzz", List.of(
                new RedeemCodes.Code("ZZZCODE1", List.of("필름 60개"), "https://zenless.hoyoverse.com/redemption?code=ZZZCODE1", null))));
        when(redeemCodes.codes(Game.WUTHERING_WAVES)).thenReturn(list("wuwa", List.of(
                new RedeemCodes.Code("WUWACODE1", List.of("별의 소리 50개"), null, Instant.parse("2026-11-01T00:00:00Z")))));
        when(coupons.codes()).thenReturn(list("bluearchive", List.of(
                new RedeemCodes.Code("HANAWOTADOTTE", List.of("청휘석 600개"), "https://mcoupon.nexon.com/bluearchive",
                        Instant.parse("2026-11-09T15:00:00Z"), "https://forum.nexon.com/bluearchive/board_view?board=1039&thread=3563998"))));
    }

    @Test
    void sendsNothingWithoutAWebhook() {
        someCodes();

        assertThat(notifier("").notifyNewCodes()).isZero();
        assertThat(notifier(null).notifyNewCodes()).isZero();
        assertThat(notifier("not a url").notifyNewCodes()).isZero();
        server.verify();
    }

    @Test
    void sendsEachGameItsOwnMessageOnce() {
        someCodes();
        expectPosts(4);

        assertThat(notifier(WEBHOOK).notifyNewCodes()).isEqualTo(4);

        server.verify();
        List<JsonNode> sent = bodies.stream().map(CodeNotifierTest::json).toList();
        // 한국 시간 10월 28일 아침. 스타레일은 목록을 받지 못해서 빠진다 (받으면 다음 확인 때 알린다)
        assertThat(sent).extracting(body -> body.path("content").asString()).containsExactly(
                "원신 새 리딤코드가 나왔어요 (10월 28일)",
                "젠레스 존 제로 새 리딤코드가 나왔어요 (10월 28일)",
                "명조 새 리딤코드가 나왔어요 (10월 28일)",
                "블루 아카이브 새 쿠폰이 나왔어요 (10월 28일)");
        for (JsonNode body : sent) {
            assertThat(body.path("username").asString()).isEqualTo("워프럭");
            assertThat(body.path("embeds")).hasSize(1);
            // 역할을 정하지 않으면 아무도 부르지 않는다
            assertThat(body.path("allowed_mentions").path("parse").isEmpty()).isTrue();
            assertThat(body.path("allowed_mentions").has("roles")).isFalse();
        }
        assertThat(sent).extracting(body -> body.path("embeds").get(0).path("title").asString())
                .containsExactly("원신 리딤코드", "젠레스 존 제로 리딤코드", "명조 리딤코드", "블루 아카이브 쿠폰");
        JsonNode genshin = sent.get(0).path("embeds").get(0);
        assertThat(genshin.path("url").asString()).isEqualTo("https://warpluck.example.com/#genshin/codes");
        assertThat(genshin.path("color").asInt()).isEqualTo(0xf1c96b);
        assertThat(genshin.path("description").asString()).isEqualTo(
                "**`GENSHINGIFT`**\n원석 60개 · 모라 10000\n[교환하기](https://genshin.hoyoverse.com/en/gift?code=GENSHINGIFT)");
        assertThat(sent.get(2).path("embeds").get(0).path("description").asString()).isEqualTo(
                "**`WUWACODE1`**\n별의 소리 50개\n10월 31일까지 · 게임 안에서 입력");
        JsonNode blueArchive = sent.get(3).path("embeds").get(0);
        assertThat(blueArchive.path("description").asString()).isEqualTo(
                "**`HANAWOTADOTTE`**\n청휘석 600개\n11월 9일 오후 11:59까지 · [쿠폰 등록](https://mcoupon.nexon.com/bluearchive)"
                        + " · [공지](https://forum.nexon.com/bluearchive/board_view?board=1039&thread=3563998)");
        assertThat(blueArchive.path("color").asInt()).isEqualTo(0x49c5ff);

        // 다음 날: 같은 코드는 다시 알리지 않는다 (새 코드가 없으면 아무것도 보내지 않는다)
        server.reset();
        assertThat(notifier(WEBHOOK).notifyNewCodes()).isZero();
        server.verify();
    }

    @Test
    void callsTheRoleSetForEachGame() {
        someCodes();
        expectPosts(4);

        // 명조는 번호, 블아는 디스코드에서 복사한 멘션 글, 원신은 잘못된 값, 모르는 게임과 웹후크 주소는 무시
        int count = notifier(WEBHOOK, " WUWA = 111111111111111111 ; bluearchive=<@&222222222222222222>,\n"
                + "genshin=abc, mars=333333333333333333, " + WEBHOOK).notifyNewCodes();

        assertThat(count).isEqualTo(4);
        List<JsonNode> sent = bodies.stream().map(CodeNotifierTest::json).toList();
        assertThat(sent).extracting(body -> body.path("content").asString()).containsExactly(
                "원신 새 리딤코드가 나왔어요 (10월 28일)",
                "젠레스 존 제로 새 리딤코드가 나왔어요 (10월 28일)",
                "<@&111111111111111111> 명조 새 리딤코드가 나왔어요 (10월 28일)",
                "<@&222222222222222222> 블루 아카이브 새 쿠폰이 나왔어요 (10월 28일)");
        // 메시지마다 그 게임 역할만 부를 수 있다
        assertThat(sent.get(0).path("allowed_mentions").has("roles")).isFalse();
        assertThat(sent.get(2).path("allowed_mentions").path("roles")).singleElement()
                .satisfies(role -> assertThat(role.asString()).isEqualTo("111111111111111111"));
        assertThat(sent.get(2).path("allowed_mentions").path("parse").isEmpty()).isTrue();
        assertThat(sent.get(3).path("allowed_mentions").path("roles")).singleElement()
                .satisfies(role -> assertThat(role.asString()).isEqualTo("222222222222222222"));
    }

    @Test
    void readsTheRoleSettingWithoutLoggingIt(CapturedOutput output) {
        assertThat(CodeNotifier.roles(null)).isEqualTo(new CodeNotifier.Roles(java.util.Map.of(), 0));
        assertThat(CodeNotifier.roles("  ")).isEqualTo(new CodeNotifier.Roles(java.util.Map.of(), 0));
        assertThat(CodeNotifier.roles("genshin=12345678901234567,starrail:12345678901234568\nzzz=<@&12345678901234569>,,wuwa=1"))
                .isEqualTo(new CodeNotifier.Roles(java.util.Map.of(
                        "genshin", "12345678901234567", "starrail", "12345678901234568", "zzz", "12345678901234569"), 1));

        notifier(WEBHOOK, "wuwa=111111111111111111, " + WEBHOOK).announce();

        assertThat(output.getAll()).contains("roles for wuwa").contains("discord role setting: 1 entries ignored")
                .doesNotContain("SECRET-TOKEN").doesNotContain("discord.test");
    }

    @Test
    void sendsOnlyCodesThatAreNew() {
        someCodes();
        expectPosts(4);
        notifier(WEBHOOK).notifyNewCodes();
        server.reset();
        bodies.clear();

        when(redeemCodes.codes(Game.ZZZ)).thenReturn(list("zzz", List.of(
                new RedeemCodes.Code("ZZZCODE1", List.of("필름 60개"), "https://zenless.hoyoverse.com/redemption?code=ZZZCODE1", null),
                new RedeemCodes.Code("ZZZCODE2", List.of("디니 30000"), "https://zenless.hoyoverse.com/redemption?code=ZZZCODE2", null))));
        // 스타레일 목록을 이제 받았다: 그 코드도 처음이라 알린다
        when(redeemCodes.codes(Game.STAR_RAIL)).thenReturn(list("starrail", List.of(
                new RedeemCodes.Code("STARRAIL1", List.of("성옥 60개"), "https://hsr.hoyoverse.com/gift?code=STARRAIL1", null))));
        expectPosts(2);

        assertThat(notifier(WEBHOOK).notifyNewCodes()).isEqualTo(2);

        server.verify();
        assertThat(json(bodies.get(0)).path("embeds").get(0).path("title").asString()).isEqualTo("붕괴: 스타레일 리딤코드");
        assertThat(json(bodies.get(1)).path("embeds").get(0).path("description").asString())
                .contains("ZZZCODE2").doesNotContain("ZZZCODE1");
    }

    @Test
    void sendsTheRestNextTimeWhenDiscordStopsHalfway() {
        someCodes();
        expectPosts(1);
        server.expect(requestTo(WEBHOOK)).andRespond(withServerError());

        // 원신은 보냈고, 젠레스에서 실패하면 그 뒤도 보내지 않는다
        assertThat(notifier(WEBHOOK).notifyNewCodes()).isEqualTo(1);
        server.verify();
        server.reset();
        bodies.clear();

        expectPosts(3);
        assertThat(notifier(WEBHOOK).notifyNewCodes()).isEqualTo(3);
        server.verify();
        assertThat(bodies).noneMatch(body -> body.contains("GENSHINGIFT"));
    }

    @Test
    void waitsBetweenMessages() {
        someCodes();
        expectPosts(4);

        long started = System.nanoTime();
        notifier(WEBHOOK, null, "0 0 9 * * *", "Asia/Seoul", Duration.ofMillis(40)).notifyNewCodes();

        // 메시지 4개 사이 3번 쉰다 (디스코드 속도 제한)
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isGreaterThanOrEqualTo(Duration.ofMillis(120));
        server.verify();
    }

    @Test
    void retriesNextTimeWhenDiscordFailsWithoutLoggingTheAddress(CapturedOutput output) {
        someCodes();
        server.expect(requestTo(WEBHOOK)).andRespond(withServerError());

        assertThat(notifier(WEBHOOK).notifyNewCodes()).isZero();
        server.verify();
        server.reset();
        server.expect(requestTo(WEBHOOK)).andRespond(withException(new IOException("connect to " + WEBHOOK + " failed")));
        assertThat(notifier(WEBHOOK).notifyNewCodes()).isZero();
        server.verify();
        server.reset();

        // 보내지 못한 코드는 알린 것으로 치지 않아서 다음에 모두 다시 보낸다
        expectPosts(4);
        assertThat(notifier(WEBHOOK).notifyNewCodes()).isEqualTo(4);
        server.verify();
        assertThat(output.getAll()).contains("discord webhook refused the notification: 500")
                .doesNotContain("SECRET-TOKEN").doesNotContain("discord.test");
    }

    @Test
    void keepsGoingAfterAnUnexpectedErrorWithoutLoggingDetails(CapturedOutput output) {
        when(redeemCodes.codes(any())).thenThrow(new IllegalStateException("boom " + WEBHOOK));

        notifier(WEBHOOK).scheduled();

        assertThat(output.getAll()).contains("discord code notification failed: IllegalStateException").doesNotContain("SECRET-TOKEN");
    }

    @Test
    void showsRewardTextAsPlainText() {
        when(redeemCodes.codes(Game.GENSHIN)).thenReturn(list("genshin", List.of(
                new RedeemCodes.Code("TRICKY1", List.of("@everyone **공짜** [링크](https://evil.test) <@&999999999999999999>", "줄\n바꿈"),
                        "https://genshin.hoyoverse.com/en/gift?code=TRICKY1", null))));
        expectPosts(1);

        notifier(WEBHOOK, "genshin=111111111111111111").notifyNewCodes();

        JsonNode body = json(bodies.getFirst());
        String description = body.path("embeds").get(0).path("description").asString();
        assertThat(description).contains("@everyone \\*\\*공짜\\*\\* \\[링크\\]\\(https://evil.test\\) <@&999999999999999999\\> · 줄 바꿈");
        // 정해 둔 역할 말고는 아무도 부르지 않는다
        assertThat(body.path("allowed_mentions").path("parse").isEmpty()).isTrue();
        assertThat(body.path("allowed_mentions").path("roles")).singleElement()
                .satisfies(role -> assertThat(role.asString()).isEqualTo("111111111111111111"));
    }

    @Test
    void splitsLongListsWithinDiscordLimits() {
        String longReward = "아주 긴 보상 이름 ".repeat(40);
        for (Game game : Game.values()) {
            List<RedeemCodes.Code> many = new ArrayList<>();
            for (int i = 0; i < 40; i++) {
                many.add(new RedeemCodes.Code("%sCODE%03d".formatted(game.slug().toUpperCase(), i), List.of(longReward),
                        "https://example.test/gift?code=" + i, null));
            }
            when(redeemCodes.codes(game)).thenReturn(list(game.slug(), many));
        }
        server.expect(ExpectedCount.manyTimes(), requestTo(WEBHOOK))
                .andExpect(request -> bodies.add(((MockClientHttpRequest) request).getBodyAsString()))
                .andRespond(withNoContent());

        assertThat(notifier(WEBHOOK, "zzz=111111111111111111").notifyNewCodes()).isEqualTo(160);

        assertThat(bodies.size()).isGreaterThan(4);
        List<String> seen = new ArrayList<>();
        List<String> called = new ArrayList<>();
        for (String raw : bodies) {
            JsonNode body = json(raw);
            assertThat(body.path("embeds").size()).isBetween(1, 10);
            // 메시지 하나에는 한 게임만
            assertThat(body.path("embeds").valueStream().map(embed -> embed.path("title").asString()).distinct()).hasSize(1);
            if (body.path("content").asString().startsWith("<@&")) {
                called.add(body.path("embeds").get(0).path("title").asString());
            } else {
                assertThat(body.path("allowed_mentions").has("roles")).isFalse();
            }
            int total = body.path("content").asString().length();
            for (JsonNode embed : body.path("embeds")) {
                String description = embed.path("description").asString();
                assertThat(description.length()).isLessThanOrEqualTo(4096);
                total += description.length() + embed.path("title").asString().length();
                java.util.regex.Matcher codes = java.util.regex.Pattern.compile("`([A-Z0-9]+)`").matcher(description);
                while (codes.find()) {
                    seen.add(codes.group(1));
                }
            }
            assertThat(total).isLessThanOrEqualTo(6000);
        }
        // 모든 코드가 한 번씩. 역할은 그 게임 첫 메시지에서 한 번만 부른다
        assertThat(seen).hasSize(160).doesNotHaveDuplicates();
        assertThat(called).containsExactly("젠레스 존 제로 리딤코드");
        assertThat(bodies).anyMatch(raw -> json(raw).path("content").asString().equals("젠레스 존 제로 새 리딤코드가 나왔어요 (10월 28일, 이어서)"));
    }

    @Test
    void schedulesOnlyWhenOnAndFallsBackToTheDefaultTime() {
        ScheduledTaskRegistrar off = new ScheduledTaskRegistrar();
        notifier("").configureTasks(off);
        assertThat(off.getCronTaskList()).isEmpty();

        ScheduledTaskRegistrar on = new ScheduledTaskRegistrar();
        notifier(WEBHOOK, null, "0 30 8 * * *", "Asia/Seoul", Duration.ZERO).configureTasks(on);
        assertThat(on.getCronTaskList()).singleElement().satisfies(task -> assertThat(task.getExpression()).isEqualTo("0 30 8 * * *"));

        // 잘못 넣은 시각·시간대로 서버가 멈추지 않는다: 오전 9시, 한국 시간
        for (String wrong : new String[] {"", "매일 9시", "0 0 25 * * *", null}) {
            ScheduledTaskRegistrar registrar = new ScheduledTaskRegistrar();
            CodeNotifier notifier = notifier(WEBHOOK, null, wrong, "Mars/Base", Duration.ZERO);
            notifier.configureTasks(registrar);
            assertThat(registrar.getCronTaskList()).singleElement()
                    .satisfies(task -> assertThat(task.getExpression()).isEqualTo("0 0 9 * * *"));
            assertThat(notifier.zone()).isEqualTo(java.time.ZoneId.of("Asia/Seoul"));
        }
    }

    @Test
    void formatsExpiryLikeTheSite() {
        assertThat(CodeNotifier.expiry(Instant.parse("2026-11-09T15:00:00Z"))).isEqualTo("11월 9일 오후 11:59까지");
        assertThat(CodeNotifier.expiry(Instant.parse("2026-03-24T02:00:00Z"))).isEqualTo("3월 24일 오전 10:59까지");
        // 날짜만 아는 목록(그날 끝 UTC 0시)은 그 날짜
        assertThat(CodeNotifier.expiry(Instant.parse("2026-10-14T00:00:00Z"))).isEqualTo("10월 13일까지");
    }
}
