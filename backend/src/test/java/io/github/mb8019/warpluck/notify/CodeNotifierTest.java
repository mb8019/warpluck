package io.github.mb8019.warpluck.notify;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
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
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import io.github.mb8019.warpluck.bluearchive.BlueArchiveCouponService;
import io.github.mb8019.warpluck.eternalreturn.EternalReturnCouponService;
import io.github.mb8019.warpluck.silverpalace.SilverPalaceCodeService;
import io.github.mb8019.warpluck.trickcal.TrickcalCouponService;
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
    private final EternalReturnCouponService eternalReturn = mock(EternalReturnCouponService.class);
    private final SilverPalaceCodeService silverPalace = mock(SilverPalaceCodeService.class);
    private final TrickcalCouponService trickcal = mock(TrickcalCouponService.class);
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
        for (String migration : new String[] {"V6__notified_code.sql", "V7__notified_code_reminded.sql"}) {
            jdbc.sql(Files.readString(Path.of("src/main/resources/db/migration", migration), StandardCharsets.UTF_8)).update();
        }
        notified = new NotifiedCodes(jdbc);
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        restClient = builder.build();
        for (Game game : Game.values()) {
            when(redeemCodes.codes(eq(game), any())).thenReturn(list(game.slug(), List.of()));
        }
        when(coupons.codes(any())).thenReturn(list("bluearchive", List.of()));
        when(eternalReturn.codes(any())).thenReturn(list("eternalreturn", List.of()));
        when(silverPalace.codes(any())).thenReturn(list("silverpalace", List.of()));
        when(trickcal.codes()).thenReturn(list("trickcal", List.of()));
    }

    private CodeNotifier notifier(String webhook) {
        return notifier(webhook, null);
    }

    private CodeNotifier notifier(String webhook, String roles) {
        return notifier(webhook, roles, "0 0 9 * * *", "Asia/Seoul", Duration.ZERO);
    }

    private CodeNotifier notifier(String webhook, String roles, String cron, String zone, Duration pause) {
        return new CodeNotifier(redeemCodes, coupons, eternalReturn, silverPalace, trickcal, notified, restClient,
                new CodeNotifyProperties(webhook, roles, "https://warpluck.example.com/", cron, zone, Duration.ofSeconds(1), null), clock, pause);
    }

    /** 그 시각(UTC)에 도는 알림 */
    private CodeNotifier notifierAt(String now, String roles) {
        return new CodeNotifier(redeemCodes, coupons, eternalReturn, silverPalace, trickcal, notified, restClient,
                new CodeNotifyProperties(WEBHOOK, roles, "https://warpluck.example.com/", "0 0 9 * * *", "Asia/Seoul", Duration.ofSeconds(1), null),
                Clock.fixed(Instant.parse(now), ZoneOffset.UTC), Duration.ZERO);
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
        when(redeemCodes.codes(eq(Game.GENSHIN), any())).thenReturn(list("genshin", List.of(
                new RedeemCodes.Code("GENSHINGIFT", List.of("원석 60개", "모라 10000"), "https://genshin.hoyoverse.com/en/gift?code=GENSHINGIFT", null))));
        when(redeemCodes.codes(eq(Game.STAR_RAIL), any())).thenReturn(new RedeemCodes("starrail", true, List.of(), null, false));
        when(redeemCodes.codes(eq(Game.ZZZ), any())).thenReturn(list("zzz", List.of(
                new RedeemCodes.Code("ZZZCODE1", List.of("폴리크롬 60개"), "https://zenless.hoyoverse.com/redemption?code=ZZZCODE1", null))));
        when(redeemCodes.codes(eq(Game.WUTHERING_WAVES), any())).thenReturn(list("wuwa", List.of(
                new RedeemCodes.Code("WUWACODE1", List.of("별의 소리 50개"), null, Instant.parse("2026-11-01T00:00:00Z")))));
        when(coupons.codes(any())).thenReturn(list("bluearchive", List.of(
                new RedeemCodes.Code("HANAWOTADOTTE", List.of("청휘석 600개"), "https://mcoupon.nexon.com/bluearchive",
                        Instant.parse("2026-11-09T15:00:00Z"), "https://forum.nexon.com/bluearchive/board_view?board=1039&thread=3563998"))));
    }

    @Test
    void sendsNothingWithoutAWebhook() {
        someCodes();

        assertThat(notifier("").notifyCodes()).isZero();
        assertThat(notifier(null).notifyCodes()).isZero();
        assertThat(notifier("not a url").notifyCodes()).isZero();
        server.verify();
    }

    @Test
    void sendsEachGameItsOwnMessageOnce() {
        someCodes();
        expectPosts(4);

        assertThat(notifier(WEBHOOK).notifyCodes()).isEqualTo(4);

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
        assertThat(notifier(WEBHOOK).notifyCodes()).isZero();
        server.verify();
    }

    @Test
    void callsTheRoleSetForEachGame() {
        someCodes();
        expectPosts(4);

        // 명조는 번호, 블아는 디스코드에서 복사한 멘션 글, 원신은 잘못된 값, 모르는 게임과 웹후크 주소는 무시
        int count = notifier(WEBHOOK, " WUWA = 111111111111111111 ; bluearchive=<@&222222222222222222>,\n"
                + "genshin=abc, mars=333333333333333333, " + WEBHOOK).notifyCodes();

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
        // 림버스(유튜브 영상 알림) 역할도 같은 설정에 넣는다
        // 코드가 없는 게임(메이플스토리 특별방송 알림)과 새로 더한 게임도 역할을 받는다
        assertThat(CodeNotifier.roles("maplestory=12345678901234567,silverpalace=12345678901234568,eternalreturn=12345678901234569"))
                .isEqualTo(new CodeNotifier.Roles(java.util.Map.of("maplestory", "12345678901234567", "silverpalace", "12345678901234568",
                        "eternalreturn", "12345678901234569"), 0));
        assertThat(CodeNotifier.roles("limbus=<@&1489852486943506533>, LIMBUS = 1489852486943506534").ids())
                .isEqualTo(java.util.Map.of("limbus", "1489852486943506534"));

        notifier(WEBHOOK, "wuwa=111111111111111111, " + WEBHOOK).announce();

        assertThat(output.getAll()).contains("roles for wuwa").contains("discord role setting: 1 entries ignored")
                .doesNotContain("SECRET-TOKEN").doesNotContain("discord.test");
    }

    @Test
    void saysSoWhenTheWebhookIsNotSet(CapturedOutput output) {
        notifier("").announce();
        notifier(null).announce();

        assertThat(output.getAll().split("discord notifications off: WARPLUCK_DISCORD_WEBHOOK_URL is not set", -1)).hasSize(3);

        notifier(WEBHOOK).announce();
        notifier("ftp://discord.test/x").announce();

        // 웹후크를 넣었으면 (잘못 넣었어도) 빠졌다고 하지 않는다
        assertThat(output.getAll().split("WARPLUCK_DISCORD_WEBHOOK_URL is not set", -1)).hasSize(3);
        assertThat(output.getAll()).contains("discord code notifications on").contains("not an http(s) address");
    }

    @Test
    void sendsOnlyCodesThatAreNew() {
        someCodes();
        expectPosts(4);
        notifier(WEBHOOK).notifyCodes();
        server.reset();
        bodies.clear();

        when(redeemCodes.codes(eq(Game.ZZZ), any())).thenReturn(list("zzz", List.of(
                new RedeemCodes.Code("ZZZCODE1", List.of("폴리크롬 60개"), "https://zenless.hoyoverse.com/redemption?code=ZZZCODE1", null),
                new RedeemCodes.Code("ZZZCODE2", List.of("데니 30000"), "https://zenless.hoyoverse.com/redemption?code=ZZZCODE2", null))));
        // 스타레일 목록을 이제 받았다: 그 코드도 처음이라 알린다
        when(redeemCodes.codes(eq(Game.STAR_RAIL), any())).thenReturn(list("starrail", List.of(
                new RedeemCodes.Code("STARRAIL1", List.of("성옥 60개"), "https://hsr.hoyoverse.com/gift?code=STARRAIL1", null))));
        expectPosts(2);

        assertThat(notifier(WEBHOOK).notifyCodes()).isEqualTo(2);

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
        assertThat(notifier(WEBHOOK).notifyCodes()).isEqualTo(1);
        server.verify();
        server.reset();
        bodies.clear();

        expectPosts(3);
        assertThat(notifier(WEBHOOK).notifyCodes()).isEqualTo(3);
        server.verify();
        assertThat(bodies).noneMatch(body -> body.contains("GENSHINGIFT"));
    }

    @Test
    void waitsBetweenMessages() {
        someCodes();
        expectPosts(4);

        long started = System.nanoTime();
        notifier(WEBHOOK, null, "0 0 9 * * *", "Asia/Seoul", Duration.ofMillis(40)).notifyCodes();

        // 메시지 4개 사이 3번 쉰다 (디스코드 속도 제한)
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isGreaterThanOrEqualTo(Duration.ofMillis(120));
        server.verify();
    }

    @Test
    void retriesNextTimeWhenDiscordFailsWithoutLoggingTheAddress(CapturedOutput output) {
        someCodes();
        server.expect(requestTo(WEBHOOK)).andRespond(withServerError());

        assertThat(notifier(WEBHOOK).notifyCodes()).isZero();
        server.verify();
        server.reset();
        server.expect(requestTo(WEBHOOK)).andRespond(withException(new IOException("connect to " + WEBHOOK + " failed")));
        assertThat(notifier(WEBHOOK).notifyCodes()).isZero();
        server.verify();
        server.reset();

        // 보내지 못한 코드는 알린 것으로 치지 않아서 다음에 모두 다시 보낸다
        expectPosts(4);
        assertThat(notifier(WEBHOOK).notifyCodes()).isEqualTo(4);
        server.verify();
        assertThat(output.getAll()).contains("discord webhook refused the notification: 500")
                .doesNotContain("SECRET-TOKEN").doesNotContain("discord.test");
    }

    @Test
    void keepsGoingAfterAnUnexpectedErrorWithoutLoggingDetails(CapturedOutput output) {
        when(redeemCodes.codes(any(), any())).thenThrow(new IllegalStateException("boom " + WEBHOOK));

        notifier(WEBHOOK).scheduled();

        assertThat(output.getAll()).contains("discord code notification failed: IllegalStateException").doesNotContain("SECRET-TOKEN");
    }

    @Test
    void showsRewardTextAsPlainText() {
        when(redeemCodes.codes(eq(Game.GENSHIN), any())).thenReturn(list("genshin", List.of(
                new RedeemCodes.Code("TRICKY1", List.of("@everyone **공짜** [링크](https://evil.test) <@&999999999999999999>", "줄\n바꿈"),
                        "https://genshin.hoyoverse.com/en/gift?code=TRICKY1", null))));
        expectPosts(1);

        notifier(WEBHOOK, "genshin=111111111111111111").notifyCodes();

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
            when(redeemCodes.codes(eq(game), any())).thenReturn(list(game.slug(), many));
        }
        server.expect(ExpectedCount.manyTimes(), requestTo(WEBHOOK))
                .andExpect(request -> bodies.add(((MockClientHttpRequest) request).getBodyAsString()))
                .andRespond(withNoContent());

        assertThat(notifier(WEBHOOK, "zzz=111111111111111111").notifyCodes()).isEqualTo(160);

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
        assertThat(off.getTriggerTaskList()).isEmpty();

        ScheduledTaskRegistrar on = new ScheduledTaskRegistrar();
        CodeNotifier set = notifier(WEBHOOK, null, "0 30 8 * * *", "Asia/Seoul", Duration.ZERO);
        set.configureTasks(on);
        assertThat(on.getTriggerTaskList()).hasSize(1);
        assertThat(set.cron()).isEqualTo("0 30 8 * * *");
        // 정한 시각(8:30)보다 5분 늦게: 2026-11-08 08:00 KST에 켜지면 08:35 KST
        assertThat(on.getTriggerTaskList().get(0).getTrigger().nextExecution(context(Instant.parse("2026-11-07T23:00:00Z"), null)))
                .isEqualTo(Instant.parse("2026-11-07T23:35:00Z"));

        // 잘못 넣은 시각·시간대로 서버가 멈추지 않는다: 오전 9시부터 밤 11시까지 30분마다, 한국 시간
        for (String wrong : new String[] {"", "매일 9시", "0 0 25 * * *", null}) {
            ScheduledTaskRegistrar registrar = new ScheduledTaskRegistrar();
            CodeNotifier notifier = notifier(WEBHOOK, null, wrong, "Mars/Base", Duration.ZERO);
            notifier.configureTasks(registrar);
            assertThat(registrar.getTriggerTaskList()).hasSize(1);
            assertThat(notifier.cron()).isEqualTo("0 0/30 9-23 * * *");
            assertThat(notifier.zone()).isEqualTo(java.time.ZoneId.of("Asia/Seoul"));
        }
    }

    /** 이터널 리턴만 따로 확인하는 시각을 넣은 알림 */
    private CodeNotifier eternalReturnNotifier(String eternalReturnCron, Clock at) {
        return new CodeNotifier(redeemCodes, coupons, eternalReturn, silverPalace, trickcal, notified, restClient,
                new CodeNotifyProperties(WEBHOOK, null, "https://warpluck.example.com/", "0 0/30 9-23 * * *", "Asia/Seoul", Duration.ofSeconds(1),
                        eternalReturnCron),
                at, Duration.ZERO);
    }

    @Test
    void checksEternalReturnCouponsOnTheirOwnScheduleToo() {
        ScheduledTaskRegistrar on = new ScheduledTaskRegistrar();
        CodeNotifier notifier = eternalReturnNotifier("0 0/10 9-23 * * *", clock);
        notifier.configureTasks(on);
        assertThat(on.getTriggerTaskList()).hasSize(2);
        assertThat(notifier.eternalReturnCron()).isEqualTo("0 0/10 9-23 * * *");
        // 늦추지 않는다: 2026-11-08 09:01 KST에 켜지면 09:10 KST, 밤 11:51 KST면 다음 날 09:00 KST
        assertThat(on.getTriggerTaskList().get(1).getTrigger().nextExecution(context(Instant.parse("2026-11-08T00:01:00Z"), null)))
                .isEqualTo(Instant.parse("2026-11-08T00:10:00Z"));
        assertThat(on.getTriggerTaskList().get(1).getTrigger().nextExecution(context(Instant.parse("2026-11-08T14:51:00Z"), null)))
                .isEqualTo(Instant.parse("2026-11-09T00:00:00Z"));

        // 비우면 따로 확인하지 않는다 (다른 게임과 같이 30분마다)
        for (String off : new String[] {"", "  ", null}) {
            ScheduledTaskRegistrar registrar = new ScheduledTaskRegistrar();
            CodeNotifier none = eternalReturnNotifier(off, clock);
            none.configureTasks(registrar);
            assertThat(registrar.getTriggerTaskList()).hasSize(1);
            assertThat(none.eternalReturnCron()).isNull();
        }
        // 잘못 넣으면 기본값(오전 9시부터 밤 11시까지 10분마다)
        ScheduledTaskRegistrar wrong = new ScheduledTaskRegistrar();
        CodeNotifier fallback = eternalReturnNotifier("10분마다", clock);
        fallback.configureTasks(wrong);
        assertThat(wrong.getTriggerTaskList()).hasSize(2);
        assertThat(fallback.eternalReturnCron()).isEqualTo(CodeNotifier.DEFAULT_ETERNAL_RETURN_CRON);

        // 웹후크가 없으면 아무것도 걸지 않는다
        ScheduledTaskRegistrar noWebhook = new ScheduledTaskRegistrar();
        new CodeNotifier(redeemCodes, coupons, eternalReturn, silverPalace, trickcal, notified, restClient,
                new CodeNotifyProperties("", null, null, null, "Asia/Seoul", Duration.ofSeconds(1), "0 0/10 9-23 * * *"), clock, Duration.ZERO)
                .configureTasks(noWebhook);
        assertThat(noWebhook.getTriggerTaskList()).isEmpty();
    }

    @Test
    void theEternalReturnCheckLooksOnlyAtEternalReturnAndSharesWhatWasSent() {
        someCodes();
        RedeemCodes.Code coupon = new RedeemCodes.Code("GLORYBLAIR", List.of("2,000 A-Coin"), null,
                Instant.parse("2026-11-18T14:59:59Z"), "https://store.steampowered.com/news/app/1049590/view/1?l=koreana");
        when(eternalReturn.codes(any())).thenReturn(list("eternalreturn", List.of(coupon)));
        CodeNotifier notifier = eternalReturnNotifier("0 0/10 9-23 * * *", Clock.fixed(Instant.parse("2026-11-17T01:10:00Z"), ZoneOffset.UTC));

        expectPosts(1);
        assertThat(notifier.notifyEternalReturn()).isEqualTo(1);
        server.verify();
        assertThat(json(bodies.getFirst()).path("content").asString()).isEqualTo("이터널 리턴 새 쿠폰이 나왔어요 (11월 17일)");
        org.mockito.Mockito.verify(eternalReturn).codes(CodeNotifier.FRESH);
        // 다른 게임 목록은 받지 않는다 (30분마다 확인할 때만)
        org.mockito.Mockito.verifyNoInteractions(redeemCodes, coupons);
        server.reset();

        // 다음 30분 확인은 다른 게임만 알리고, 이미 알린 이터널 리턴 쿠폰은 다시 보내지 않는다
        expectPosts(4);
        assertThat(notifier.notifyCodes()).isEqualTo(4);
        server.verify();
        assertThat(bodies.subList(1, bodies.size())).noneMatch(raw -> raw.contains("GLORYBLAIR"));
        server.reset();

        // 다시 이터널 리턴만 확인해도 보낼 것이 없다
        assertThat(notifier.notifyEternalReturn()).isZero();
        server.verify();
    }

    @Test
    void overlappingChecksNeverSendTheSameCouponTwice() throws Exception {
        RedeemCodes.Code coupon = new RedeemCodes.Code("S13D7GLORY", List.of(), null,
                Instant.parse("2026-11-18T14:59:59Z"), null);
        java.util.concurrent.CountDownLatch inside = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
        when(eternalReturn.codes(any())).thenAnswer(invocation -> {
            if (calls.getAndIncrement() == 0) {
                // 첫 확인이 목록을 받는 동안 두 번째 확인이 들어온다
                inside.countDown();
                release.await(5, java.util.concurrent.TimeUnit.SECONDS);
            }
            return list("eternalreturn", List.of(coupon));
        });
        CodeNotifier notifier = eternalReturnNotifier("0 0/10 9-23 * * *", Clock.fixed(Instant.parse("2026-11-17T01:05:00Z"), ZoneOffset.UTC));
        expectPosts(1);
        java.util.concurrent.atomic.AtomicInteger sent = new java.util.concurrent.atomic.AtomicInteger();
        Thread all = Thread.ofVirtual().start(() -> sent.addAndGet(notifier.notifyCodes()));
        assertThat(inside.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        Thread only = Thread.ofVirtual().start(() -> sent.addAndGet(notifier.notifyEternalReturn()));
        Thread.sleep(100);
        release.countDown();
        all.join(5000);
        only.join(5000);
        assertThat(sent.get()).isEqualTo(1);
        server.verify();
        assertThat(bodies).hasSize(1);
    }

    private static org.springframework.scheduling.TriggerContext context(Instant now, Instant lastCompletion) {
        org.springframework.scheduling.support.SimpleTriggerContext context =
                new org.springframework.scheduling.support.SimpleTriggerContext(Clock.fixed(now, ZoneOffset.UTC));
        if (lastCompletion != null) {
            context.update(lastCompletion.minusSeconds(2), lastCompletion.minusSeconds(2), lastCompletion);
        }
        return context;
    }

    @Test
    void checksFiveMinutesAfterEachScheduledTime() {
        // 블루 아카이브 쿠폰 공지는 정각(19:00 KST)에 올라오는데, 19:00:03에 확인하면 아직 목록에 없었다
        var trigger = CodeNotifier.delayed(new org.springframework.scheduling.support.CronTrigger(CodeNotifier.DEFAULT_CRON,
                java.time.ZoneId.of("Asia/Seoul")), CodeNotifier.DELAY);
        // 18:40에 켜지면 19:05
        assertThat(trigger.nextExecution(context(Instant.parse("2026-11-08T09:40:00Z"), null))).isEqualTo(Instant.parse("2026-11-08T10:05:00Z"));
        // 19:02에 켜져도 19시 확인을 건너뛰지 않는다
        assertThat(trigger.nextExecution(context(Instant.parse("2026-11-08T10:02:00Z"), null))).isEqualTo(Instant.parse("2026-11-08T10:05:00Z"));
        // 19:05 확인이 끝나면 다음은 19:35, 그다음은 20:05 (30분마다)
        assertThat(trigger.nextExecution(context(Instant.parse("2026-11-08T10:05:03Z"), Instant.parse("2026-11-08T10:05:03Z"))))
                .isEqualTo(Instant.parse("2026-11-08T10:35:00Z"));
        assertThat(trigger.nextExecution(context(Instant.parse("2026-11-08T10:35:03Z"), Instant.parse("2026-11-08T10:35:03Z"))))
                .isEqualTo(Instant.parse("2026-11-08T11:05:00Z"));
        // 23:35 다음은 다음 날 09:05
        assertThat(trigger.nextExecution(context(Instant.parse("2026-11-08T14:35:02Z"), Instant.parse("2026-11-08T14:35:02Z"))))
                .isEqualTo(Instant.parse("2026-11-09T00:05:00Z"));
    }

    @Test
    void asksForFreshListsWhenItChecks() {
        notifier(WEBHOOK).notifyCodes();
        for (Game game : Game.values()) {
            org.mockito.Mockito.verify(redeemCodes).codes(game, CodeNotifier.FRESH);
        }
        org.mockito.Mockito.verify(coupons).codes(CodeNotifier.FRESH);
    }

    @Test
    void announcesEternalReturnCouponsWithTheNoticeAndRole() {
        RedeemCodes.Code coupon = new RedeemCodes.Code("SEASON13GLORY", List.of("200 이벤트 NP (3일)", "2,000 A-Coin"), null,
                Instant.parse("2026-11-10T15:00:00Z"), "https://store.steampowered.com/news/app/1049590/view/680765564125187187?l=koreana");
        when(eternalReturn.codes(any())).thenReturn(list("eternalreturn", List.of(coupon)));
        expectPosts(1);
        assertThat(notifierAt("2026-11-04T00:00:00Z", "eternalreturn=333333333333333333").notifyCodes()).isEqualTo(1);
        server.verify();
        JsonNode body = json(bodies.getFirst());
        assertThat(body.path("content").asString()).isEqualTo("<@&333333333333333333> 이터널 리턴 새 쿠폰이 나왔어요 (11월 4일)");
        JsonNode embed = body.path("embeds").get(0);
        assertThat(embed.path("title").asString()).isEqualTo("이터널 리턴 쿠폰");
        assertThat(embed.path("url").asString()).isEqualTo("https://warpluck.example.com/#eternalreturn/codes");
        // 분까지 보여 주고, 게임 안에서 입력한다는 안내와 공지 링크
        assertThat(embed.path("description").asString()).isEqualTo("**`SEASON13GLORY`**\n200 이벤트 NP \\(3일\\) · 2,000 A-Coin\n"
                + "11월 10일 오후 11:59까지 · 게임 안에서 입력 · [공지](https://store.steampowered.com/news/app/1049590/view/680765564125187187?l=koreana)");
        org.mockito.Mockito.verify(eternalReturn).codes(CodeNotifier.FRESH);
        server.reset();

        // 하루 전(11월 9일) 아침: 마감 알림 한 번
        expectPosts(1);
        assertThat(notifierAt("2026-11-09T00:00:00Z", null).notifyCodes()).isEqualTo(1);
        assertThat(json(bodies.get(1)).path("content").asString()).isEqualTo("이터널 리턴 쿠폰이 곧 끝나요 (11월 9일)");
    }

    @Test
    void announcesSilverPalaceCodesWithTheRedeemPageAndNotice() {
        // 12월 21일 23:59(UTC+8)까지 = 한국 시간 12월 22일 오전 12:59까지
        RedeemCodes.Code code = new RedeemCodes.Code("SILVERPALACE1214", List.of("리액터 결정 1,600", "온스 30,000"),
                "https://silverpalace.elementagames.com/special/gift/", Instant.parse("2026-12-21T16:00:00Z"),
                "https://silverpalace.elementagames.com/ko-kr/newsDetail?id=230");
        when(silverPalace.codes(any())).thenReturn(list("silverpalace", List.of(code)));
        expectPosts(1);
        assertThat(notifierAt("2026-12-14T03:00:00Z", "silverpalace=444444444444444444").notifyCodes()).isEqualTo(1);
        server.verify();
        JsonNode body = json(bodies.getFirst());
        assertThat(body.path("content").asString()).isEqualTo("<@&444444444444444444> 실버 팰리스 새 리딤코드가 나왔어요 (12월 14일)");
        JsonNode embed = body.path("embeds").get(0);
        assertThat(embed.path("title").asString()).isEqualTo("실버 팰리스 리딤코드");
        assertThat(embed.path("url").asString()).isEqualTo("https://warpluck.example.com/#silverpalace/codes");
        assertThat(embed.path("description").asString()).isEqualTo("**`SILVERPALACE1214`**\n리액터 결정 1,600 · 온스 30,000\n"
                + "12월 22일 오전 12:59까지 · [교환 코드 페이지](https://silverpalace.elementagames.com/special/gift/)"
                + " · [공지](https://silverpalace.elementagames.com/ko-kr/newsDetail?id=230)");
        org.mockito.Mockito.verify(silverPalace).codes(CodeNotifier.FRESH);
        server.reset();

        // 이틀 전에는 조용하고, 마지막 날의 전날(12월 21일) 아침에 마감 알림 한 번
        assertThat(notifierAt("2026-12-20T00:00:00Z", null).notifyCodes()).isZero();
        expectPosts(1);
        assertThat(notifierAt("2026-12-21T00:00:00Z", null).notifyCodes()).isEqualTo(1);
        assertThat(json(bodies.get(1)).path("content").asString()).isEqualTo("실버 팰리스 리딤코드가 곧 끝나요 (12월 21일)");
        server.reset();
        assertThat(notifierAt("2026-12-21T12:00:00Z", null).notifyCodes()).isZero();
    }

    @Test
    void theEternalReturnCheckLeavesSilverPalaceAlone() {
        when(silverPalace.codes(any())).thenReturn(list("silverpalace", List.of(
                new RedeemCodes.Code("SILVERPALACE1214", List.of(), null, Instant.parse("2026-12-21T16:00:00Z"), null))));
        CodeNotifier notifier = eternalReturnNotifier("0 0/10 9-23 * * *", Clock.fixed(Instant.parse("2026-12-14T03:10:00Z"), ZoneOffset.UTC));
        assertThat(notifier.notifyEternalReturn()).isZero();
        org.mockito.Mockito.verifyNoInteractions(silverPalace);
    }

    @Test
    void remindsOnceOnTheDayBeforeACodeEnds() {
        // 블아 쿠폰: 11월 9일 오후 11:59(한국 시간)까지. 원신은 기한을 모른다
        RedeemCodes.Code coupon = new RedeemCodes.Code("HANAWOTADOTTE", List.of("청휘석 600개"), "https://mcoupon.nexon.com/bluearchive",
                Instant.parse("2026-11-09T15:00:00Z"), "https://forum.nexon.com/bluearchive/board_view?board=1039&thread=3563998");
        RedeemCodes.Code genshin = new RedeemCodes.Code("GENSHINGIFT", List.of("원석 60개"), "https://genshin.hoyoverse.com/en/gift?code=GENSHINGIFT", null);
        when(coupons.codes(any())).thenReturn(list("bluearchive", List.of(coupon)));
        when(redeemCodes.codes(eq(Game.GENSHIN), any())).thenReturn(list("genshin", List.of(genshin)));
        expectPosts(2);
        assertThat(notifierAt("2026-11-01T00:00:00Z", "bluearchive=222222222222222222").notifyCodes()).isEqualTo(2);
        server.verify();
        server.reset();
        bodies.clear();

        // 이틀 전(11월 7일)에는 아직 보내지 않는다
        assertThat(notifierAt("2026-11-07T00:00:00Z", "bluearchive=222222222222222222").notifyCodes()).isZero();
        server.verify();

        // 하루 전(11월 8일) 아침 9시: 마감 알림 한 번, 그 게임 역할을 부른다
        expectPosts(1);
        assertThat(notifierAt("2026-11-08T00:00:00Z", "bluearchive=222222222222222222").notifyCodes()).isEqualTo(1);
        server.verify();
        JsonNode body = json(bodies.getFirst());
        assertThat(body.path("content").asString()).isEqualTo("<@&222222222222222222> 블루 아카이브 쿠폰이 곧 끝나요 (11월 8일)");
        assertThat(body.path("allowed_mentions").path("roles")).singleElement()
                .satisfies(role -> assertThat(role.asString()).isEqualTo("222222222222222222"));
        JsonNode embed = body.path("embeds").get(0);
        assertThat(embed.path("title").asString()).isEqualTo("블루 아카이브 쿠폰 마감 임박");
        assertThat(embed.path("url").asString()).isEqualTo("https://warpluck.example.com/#bluearchive/codes");
        assertThat(embed.path("description").asString()).startsWith("**`HANAWOTADOTTE`**").contains("11월 9일 오후 11:59까지");
        server.reset();

        // 같은 날 다음 확인, 마지막 날, 끝난 뒤에도 다시 보내지 않는다
        for (String at : new String[] {"2026-11-08T01:00:00Z", "2026-11-09T00:00:00Z", "2026-11-09T16:00:00Z"}) {
            assertThat(notifierAt(at, null).notifyCodes()).isZero();
        }
        server.verify();
    }

    @Test
    void remindsOnTheLastDayWhenTheDayBeforeWasMissedButNotAfterTheEnd() {
        // 명조 목록은 날짜만 안다: 10월 29일까지 (UTC 10월 30일 0시로 받는다). 다른 하나는 이미 끝났는데 목록에 남아 있다
        RedeemCodes.Code wuwa = new RedeemCodes.Code("WUWALAST", List.of("별의 소리 50개"), null, Instant.parse("2026-10-30T00:00:00Z"));
        RedeemCodes.Code over = new RedeemCodes.Code("WUWAOVER", List.of(), null, Instant.parse("2026-10-28T23:00:00Z"));
        when(redeemCodes.codes(eq(Game.WUTHERING_WAVES), any())).thenReturn(list("wuwa", List.of(wuwa, over)));
        notified.add("wuwa", List.of("WUWALAST", "WUWAOVER"), Instant.parse("2026-10-20T00:00:00Z"));
        // 하루 전에 서버가 꺼져 있었다: 마지막 날(10월 29일) 첫 확인 때 보낸다
        expectPosts(1);

        assertThat(notifierAt("2026-10-29T00:00:00Z", "wuwa=111111111111111111").notifyCodes()).isEqualTo(1);

        server.verify();
        JsonNode body = json(bodies.getFirst());
        assertThat(body.path("content").asString()).isEqualTo("<@&111111111111111111> 명조 리딤코드가 곧 끝나요 (10월 29일)");
        assertThat(body.path("embeds").get(0).path("description").asString())
                .isEqualTo("**`WUWALAST`**\n별의 소리 50개\n10월 29일까지 · 게임 안에서 입력");
    }

    @Test
    void sendsNewCodesFirstAndRetriesAFailedReminder() {
        RedeemCodes.Code wuwa = new RedeemCodes.Code("WUWASOON", List.of(), null, Instant.parse("2026-10-30T00:00:00Z"));
        when(redeemCodes.codes(eq(Game.WUTHERING_WAVES), any())).thenReturn(list("wuwa", List.of(wuwa)));
        notified.add("wuwa", List.of("WUWASOON"), Instant.parse("2026-10-20T00:00:00Z"));
        when(redeemCodes.codes(eq(Game.ZZZ), any())).thenReturn(list("zzz", List.of(
                new RedeemCodes.Code("ZZZNEW", List.of(), "https://zenless.hoyoverse.com/redemption?code=ZZZNEW", null))));
        expectPosts(1);
        server.expect(requestTo(WEBHOOK)).andRespond(withServerError());

        // 새 코드(젠레스)를 먼저 보내고, 마감 알림(명조)은 실패
        assertThat(notifier(WEBHOOK).notifyCodes()).isEqualTo(1);
        server.verify();
        assertThat(json(bodies.getFirst()).path("content").asString()).isEqualTo("젠레스 존 제로 새 리딤코드가 나왔어요 (10월 28일)");
        server.reset();
        bodies.clear();

        // 보내지 못한 마감 알림만 다음 확인 때 다시 보낸다
        expectPosts(1);
        assertThat(notifier(WEBHOOK).notifyCodes()).isEqualTo(1);
        server.verify();
        assertThat(json(bodies.getFirst()).path("content").asString()).isEqualTo("명조 리딤코드가 곧 끝나요 (10월 28일)");
    }

    @Test
    void aNewCodeThatEndsSoonIsNotRemindedAgain() {
        // 밤에 나와서 다음 날 밤까지만 쓰는 코드 (방송 코드처럼): 새 코드 알림에 기한이 적혀 있으니 마감 알림을 따로 보내지 않는다
        when(redeemCodes.codes(eq(Game.STAR_RAIL), any())).thenReturn(list("starrail", List.of(
                new RedeemCodes.Code("LIVESTREAM1", List.of("성옥 100개"), "https://hsr.hoyoverse.com/gift?code=LIVESTREAM1",
                        Instant.parse("2026-10-29T14:59:00Z")))));
        expectPosts(1);

        assertThat(notifierAt("2026-10-28T12:00:00Z", "starrail=555555555555555555").notifyCodes()).isEqualTo(1);

        server.verify();
        JsonNode body = json(bodies.getFirst());
        assertThat(body.path("content").asString()).isEqualTo("<@&555555555555555555> 붕괴: 스타레일 새 리딤코드가 나왔어요 (10월 28일)");
        assertThat(body.path("embeds").get(0).path("description").asString()).contains("10월 29일 오후 11:58까지");
        server.reset();
        // 다음 날 아침에도 보내지 않는다
        assertThat(notifierAt("2026-10-29T00:00:00Z", "starrail=555555555555555555").notifyCodes()).isZero();
        server.verify();
    }

    @Test
    void doesNotCountARedirectAsSent() {
        someCodes();
        // 웹후크 주소가 옮겨졌다고 답하면(리다이렉트는 따라가지 않는다) 디스코드는 글을 받지 못한 것이다
        server.expect(ExpectedCount.manyTimes(), requestTo(WEBHOOK))
                .andRespond(withStatus(HttpStatus.MOVED_PERMANENTLY).header("Location", "https://discord.com/api/webhooks/123/SECRET-TOKEN-xyz"));

        assertThat(notifier(WEBHOOK).notifyCodes()).isZero();
        assertThat(notified.sent().notified()).isEmpty();
    }

    @Test
    void showsBlueArchiveDeadlinesToTheMinuteEvenAtUtcMidnight() {
        // 블아 쿠폰은 늘 분까지 아는 기한: 한국 시간 11월 9일 오전 8시 59분까지 (= UTC 11월 9일 0시)
        RedeemCodes.Code coupon = new RedeemCodes.Code("MORNINGCOUPON", List.of("청휘석 100개"), "https://mcoupon.nexon.com/bluearchive",
                Instant.parse("2026-11-09T00:00:00Z"), "https://forum.nexon.com/bluearchive/board_view?board=1039&thread=1");
        when(coupons.codes(any())).thenReturn(list("bluearchive", List.of(coupon)));
        expectPosts(1);
        notifierAt("2026-11-01T00:00:00Z", null).notifyCodes();
        server.verify();
        assertThat(json(bodies.getFirst()).path("embeds").get(0).path("description").asString()).contains("11월 9일 오전 8:59까지");
        server.reset();

        // 마감 알림은 하루 전(11월 8일)에: 이틀 전(11월 7일)에는 보내지 않는다
        assertThat(notifierAt("2026-11-07T00:00:00Z", null).notifyCodes()).isZero();
        server.verify();
        expectPosts(1);
        assertThat(notifierAt("2026-11-08T00:00:00Z", null).notifyCodes()).isEqualTo(1);
        server.verify();
    }

    @Test
    void findsTheLastDayLikeTheSite() {
        java.time.LocalDate oct29 = java.time.LocalDate.of(2026, 10, 29);
        // 날짜만 아는 목록: UTC 0시 → 전날
        assertThat(CodeNotifier.lastDay(Instant.parse("2026-10-30T00:00:00Z"), false)).isEqualTo(oct29);
        // 시각이 있는 기한: 한국 시간으로 (자정에 끝나면 전날)
        assertThat(CodeNotifier.lastDay(Instant.parse("2026-10-29T15:00:00Z"), false)).isEqualTo(oct29);
        assertThat(CodeNotifier.lastDay(Instant.parse("2026-10-29T14:59:00Z"), false)).isEqualTo(oct29);
        assertThat(CodeNotifier.lastDay(Instant.parse("2026-10-28T15:01:00Z"), false)).isEqualTo(oct29);
        Instant now = Instant.parse("2026-10-28T00:00:00Z");
        RedeemCodes.Code noExpiry = new RedeemCodes.Code("A", List.of(), null, null);
        RedeemCodes.Code twoDays = new RedeemCodes.Code("B", List.of(), null, Instant.parse("2026-10-30T15:00:00Z"));
        RedeemCodes.Code tomorrow = new RedeemCodes.Code("C", List.of(), null, Instant.parse("2026-10-29T15:00:00Z"));
        RedeemCodes.Code ended = new RedeemCodes.Code("D", List.of(), null, now);
        assertThat(CodeNotifier.endsBy(noExpiry, false, oct29, now)).isFalse();
        assertThat(CodeNotifier.endsBy(twoDays, false, oct29, now)).isFalse();
        assertThat(CodeNotifier.endsBy(tomorrow, false, oct29, now)).isTrue();
        assertThat(CodeNotifier.endsBy(ended, false, oct29, now)).isFalse();
    }

    @Test
    void formatsExpiryLikeTheSite() {
        assertThat(CodeNotifier.expiry(Instant.parse("2026-11-09T15:00:00Z"), false)).isEqualTo("11월 9일 오후 11:59까지");
        assertThat(CodeNotifier.expiry(Instant.parse("2026-03-24T02:00:00Z"), false)).isEqualTo("3월 24일 오전 10:59까지");
        // 날짜만 아는 목록(그날 끝 UTC 0시)은 그 날짜
        assertThat(CodeNotifier.expiry(Instant.parse("2026-10-14T00:00:00Z"), false)).isEqualTo("10월 13일까지");
        // 블아 쿠폰처럼 분까지 아는 기한은 UTC 0시여도 시각까지
        assertThat(CodeNotifier.expiry(Instant.parse("2026-10-14T00:00:00Z"), true)).isEqualTo("10월 14일 오전 8:59까지");
        assertThat(CodeNotifier.lastDay(Instant.parse("2026-10-14T00:00:00Z"), true)).isEqualTo(java.time.LocalDate.of(2026, 10, 14));
    }

    @Test
    void sendsTrickcalCouponsOnceWithTheEntryPageAndThePost() {
        RedeemCodes.Code coupon = new RedeemCodes.Code("NEWYEARGIFT", List.of("엘리프 2,027개"), "http://coupon.a.prod.service.trickcal.io",
                Instant.parse("2027-01-14T02:00:00Z"), "https://www.youtube.com/post/Ugkx6Sg1L_4qYoJLwbVEM0vwySyQKPLtJ07J");
        when(trickcal.codes()).thenReturn(list("trickcal", List.of(coupon)));

        expectPosts(1);
        assertThat(notifierAt("2027-01-02T03:05:00Z", "trickcal=123456789012345678").notifyCodes()).isEqualTo(1);
        server.verify();
        tools.jackson.databind.JsonNode sent = json(bodies.getFirst());
        assertThat(sent.path("content").asString()).isEqualTo("<@&123456789012345678> 트릭컬 새 쿠폰이 나왔어요 (1월 2일)");
        assertThat(sent.path("embeds").path(0).path("url").asString()).isEqualTo("https://warpluck.example.com/#trickcal/codes");
        assertThat(sent.path("embeds").path(0).path("description").asString()).contains("**`NEWYEARGIFT`**", "엘리프 2,027개", "1월 14일 오전 10:59",
                "[쿠폰 입력](http://coupon.a.prod.service.trickcal.io)", "[공지](https://www.youtube.com/post/Ugkx6Sg1L_4qYoJLwbVEM0vwySyQKPLtJ07J)");
        server.reset();
        assertThat(notifierAt("2027-01-02T03:35:00Z", null).notifyCodes()).isZero();

        // 마감 하루 전에 한 번
        server.reset();
        expectPosts(1);
        assertThat(notifierAt("2027-01-13T00:05:00Z", null).notifyCodes()).isEqualTo(1);
        server.verify();
        assertThat(json(bodies.getLast()).path("content").asString()).isEqualTo("트릭컬 쿠폰이 곧 끝나요 (1월 13일)");
        server.reset();
        assertThat(notifierAt("2027-01-13T00:35:00Z", null).notifyCodes()).isZero();
    }
}
