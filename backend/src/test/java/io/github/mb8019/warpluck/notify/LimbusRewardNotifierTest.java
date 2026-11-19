package io.github.mb8019.warpluck.notify;

import static org.assertj.core.api.Assertions.assertThat;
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
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(OutputCaptureExtension.class)
class LimbusRewardNotifierTest {

    private static final String WEBHOOK = "https://discord.test/api/webhooks/123/SECRET-TOKEN-xyz";
    private static final String ROLE = "1489852486943506533";
    private static final String URL = "https://store.steampowered.com/news/app/1973530/view/690899935132909892?l=koreana";
    /** 한국 시간 2026년 11월 12일 밤 10시 (공지가 올라온 날 저녁) */
    private static final Instant EVENING = Instant.parse("2026-11-12T13:00:00Z");
    private static final LimbusRewardNotifier.Alert APOLOGY = new LimbusRewardNotifier.Alert("690899935132909892#0",
            "제10회 발푸르기스의 밤 인격 상향 조정 및 전투 기획에 대한 사과 보상", "광기 ×1,300",
            "2026년 11월 26일 10:00 이전에 게임 계정을 생성한 모든 유저", Instant.parse("2026-11-12T14:00:00Z"),
            Instant.parse("2026-11-26T01:00:00Z"), "제10회 발푸르기스의 밤 … 안내드립니다.", URL);

    private final List<String> bodies = new ArrayList<>();
    private NotifiedNews notified;
    private MockRestServiceServer discord;
    private RestClient client;

    @BeforeEach
    void setUp() throws IOException {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                "jdbc:h2:mem:rewards-" + UUID.randomUUID() + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "");
        JdbcClient jdbc = JdbcClient.create(dataSource);
        // 실제 마이그레이션 SQL로 표를 만든다
        jdbc.sql(Files.readString(Path.of("src/main/resources/db/migration/V9__notified_news.sql"), StandardCharsets.UTF_8)).update();
        notified = new NotifiedNews(jdbc);
        RestClient.Builder builder = RestClient.builder();
        discord = MockRestServiceServer.bindTo(builder).build();
        client = builder.build();
    }

    private LimbusRewardNotifier notifier(String roles, Instant now) {
        return notifier(WEBHOOK, roles, now);
    }

    private LimbusRewardNotifier notifier(String webhook, String roles, Instant now) {
        return new LimbusRewardNotifier(notified, client,
                new CodeNotifyProperties(webhook, roles, null, "0 0 9-23 * * *", "Asia/Seoul", Duration.ofSeconds(1), null), Clock.fixed(now, ZoneOffset.UTC));
    }

    private void expectPost() {
        discord.expect(requestTo(WEBHOOK)).andExpect(request -> bodies.add(((MockClientHttpRequest) request).getBodyAsString()))
                .andRespond(withNoContent());
    }

    private JsonNode body(int index) {
        return JsonMapper.shared().readTree(bodies.get(index));
    }

    @Test
    void announcesARewardOnceWithItemsDeadlineAndTarget() {
        expectPost();
        assertThat(notifier("limbus=" + ROLE, EVENING).announce(List.of(APOLOGY))).isEqualTo(1);
        discord.verify();

        JsonNode body = body(0);
        assertThat(body.path("username").asString()).isEqualTo("워프럭");
        assertThat(body.path("content").asString()).isEqualTo("<@&" + ROLE + "> 림버스 컴퍼니 우편 보상이 있어요");
        JsonNode embed = body.path("embeds").get(0);
        assertThat(embed.path("title").asString()).isEqualTo("제10회 발푸르기스의 밤 인격 상향 조정 및 전투 기획에 대한 사과 보상");
        assertThat(embed.path("url").asString()).isEqualTo(URL);
        assertThat(embed.path("color").asInt()).isEqualTo(0xf39a3d);
        // 아직 받을 수 없으면(밤 11시부터) 언제부터인지도 적는다
        assertThat(embed.path("description").asString()).isEqualTo("**광기 ×1,300**\n"
                + "11월 26일(목) 오전 10:00까지 게임에서 받기 (11월 12일(목) 오후 11:00부터)\n"
                + "대상: 2026년 11월 26일 10:00 이전에 게임 계정을 생성한 모든 유저");
        assertThat(body.path("allowed_mentions").path("roles")).singleElement().satisfies(role -> assertThat(role.asString()).isEqualTo(ROLE));
        assertThat(body.path("allowed_mentions").path("parse").isEmpty()).isTrue();

        // 같은 보상은 다시 보내지 않는다 (서버를 다시 켜도: 기록이 DB에 있다)
        discord.reset();
        assertThat(notifier("limbus=" + ROLE, EVENING.plus(Duration.ofHours(1))).announce(List.of(APOLOGY))).isZero();
        discord.verify();
    }

    @Test
    void aStartWithoutATimeIsWrittenAsADate() {
        // 10주년 기념 보상: "11월 19일 정기 업데이트 이후 ~ 12월 17일 10:00" → 시작은 날짜만
        LimbusRewardNotifier.Alert anniversary = new LimbusRewardNotifier.Alert("690899935132911478#0", "Project Moon 10주년 기념 보상",
                "광기 ×1,300 · 3성 인격 출현 추출 티켓 ×1", null, Instant.parse("2026-11-18T15:00:00Z"), Instant.parse("2026-12-17T01:00:00Z"),
                "Project Moon 10주년 기념 보상 지급 안내", "https://store.steampowered.com/news/app/1973530/view/690899935132911478?l=koreana");
        expectPost();
        assertThat(notifier("limbus=" + ROLE, Instant.parse("2026-11-18T03:00:00Z")).announce(List.of(anniversary))).isEqualTo(1);
        discord.verify();
        JsonNode embed = body(0).path("embeds").get(0);
        assertThat(embed.path("title").asString()).isEqualTo("Project Moon 10주년 기념 보상");
        assertThat(embed.path("description").asString())
                .isEqualTo("**광기 ×1,300 · 3성 인격 출현 추출 티켓 ×1**\n12월 17일(목) 오전 10:00까지 게임에서 받기 (11월 19일(목)부터)");
    }

    private static final LimbusRewardNotifier.Alert ANNIVERSARY = new LimbusRewardNotifier.Alert("690899935132911478#0",
            "Project Moon 10주년 기념 보상", "광기 ×1,300 · 3성 인격 출현 추출 티켓 ×1", null, Instant.parse("2026-11-18T15:00:00Z"),
            Instant.parse("2026-12-17T01:00:00Z"), "Project Moon 10주년 기념 보상 지급 안내",
            "https://store.steampowered.com/news/app/1973530/view/690899935132911478?l=koreana");

    @Test
    void callsAgainOnTheDayARewardAnnouncedInAdvanceOpens() {
        // 11월 18일 낮: 공지를 읽자마자 알린다 ("11월 19일(목)부터")
        expectPost();
        assertThat(notifier("limbus=" + ROLE, Instant.parse("2026-11-18T03:16:00Z")).announce(List.of(ANNIVERSARY))).isEqualTo(1);
        discord.verify();
        assertThat(body(0).path("embeds").get(0).path("description").asString()).endsWith("(11월 19일(목)부터)");
        discord.reset();

        // 그날 저녁과 다음 날 새벽(받을 수 있게 됐지만 밤)에는 보내지 않는다
        assertThat(notifier("limbus=" + ROLE, Instant.parse("2026-11-18T10:00:00Z")).announce(List.of(ANNIVERSARY))).isZero();
        assertThat(notifier("limbus=" + ROLE, Instant.parse("2026-11-18T16:00:00Z")).announce(List.of(ANNIVERSARY))).isZero();
        discord.verify();

        // 받을 수 있게 된 날 아침 9시 첫 확인에 한 번 더 부른다
        expectPost();
        assertThat(notifier("limbus=" + ROLE, Instant.parse("2026-11-19T00:05:00Z")).announce(List.of(ANNIVERSARY))).isEqualTo(1);
        discord.verify();
        JsonNode body = body(1);
        assertThat(body.path("content").asString()).isEqualTo("<@&" + ROLE + "> 림버스 컴퍼니 우편 보상을 오늘부터 받을 수 있어요");
        assertThat(body.path("allowed_mentions").path("roles")).singleElement().satisfies(role -> assertThat(role.asString()).isEqualTo(ROLE));
        JsonNode embed = body.path("embeds").get(0);
        assertThat(embed.path("title").asString()).isEqualTo("Project Moon 10주년 기념 보상");
        assertThat(embed.path("description").asString())
                .isEqualTo("**광기 ×1,300 · 3성 인격 출현 추출 티켓 ×1**\n12월 17일(목) 오전 10:00까지 게임에서 받기");
        discord.reset();

        assertThat(notifier("limbus=" + ROLE, Instant.parse("2026-11-19T01:00:00Z")).announce(List.of(ANNIVERSARY))).isZero();
        discord.verify();
        assertThat(notified.seen(LimbusRewardNotifier.SOURCE)).containsExactlyInAnyOrder("690899935132911478#0", "690899935132911478#0#open");
    }

    @Test
    void aRewardAlreadyAnnouncedBeforeThisAlertExistedIsCalledOnlyOnItsOpeningDay() {
        // 받기 시작 알림이 생기기 전에 알린 보상 (기록에 #open이 없다)
        notified.add(LimbusRewardNotifier.SOURCE, ANNIVERSARY.id(), Instant.parse("2026-11-18T03:16:00Z"));
        notified.add(LimbusRewardNotifier.SOURCE, APOLOGY.id(), EVENING);
        // 사과 보상은 받기 시작한 지 일주일이 지나서 다시 부르지 않고, 10주년 보상은 시작한 날이라 부른다
        expectPost();
        assertThat(notifier(null, Instant.parse("2026-11-19T07:40:00Z")).announce(List.of(APOLOGY, ANNIVERSARY))).isEqualTo(1);
        discord.verify();
        assertThat(body(0).path("content").asString()).isEqualTo("림버스 컴퍼니 우편 보상을 오늘부터 받을 수 있어요");
        assertThat(body(0).path("embeds").get(0).path("title").asString()).isEqualTo("Project Moon 10주년 기념 보상");
        discord.reset();

        // 하루가 지나면 부르지 않는다 (늦게 켠 서버가 지난 보상을 다시 부르지 않게)
        notified.add(LimbusRewardNotifier.SOURCE, "3#0", EVENING);
        LimbusRewardNotifier.Alert older = new LimbusRewardNotifier.Alert("3#0", "지난 보상", "광기 ×100", null,
                Instant.parse("2026-11-18T15:00:00Z"), Instant.parse("2026-12-17T01:00:00Z"), "지난 공지", URL);
        assertThat(notifier(null, Instant.parse("2026-11-19T15:00:00Z")).announce(List.of(older))).isZero();
        discord.verify();
    }

    @Test
    void aTimedStartLaterThanSixHoursIsCalledWhenItComes() {
        // 11월 20일 오후 2시부터 (첫 알림은 그 전날 낮)
        LimbusRewardNotifier.Alert timed = new LimbusRewardNotifier.Alert("4#0", "점검 보상", "광기 ×300", null,
                Instant.parse("2026-11-20T05:00:00Z"), Instant.parse("2026-11-27T01:00:00Z"), "점검 안내", URL);
        expectPost();
        assertThat(notifier(null, Instant.parse("2026-11-19T03:00:00Z")).announce(List.of(timed))).isEqualTo(1);
        discord.verify();
        assertThat(body(0).path("embeds").get(0).path("description").asString()).endsWith("(11월 20일(금) 오후 2:00부터)");
        discord.reset();
        assertThat(notifier(null, Instant.parse("2026-11-20T04:55:00Z")).announce(List.of(timed))).isZero();
        discord.verify();
        expectPost();
        assertThat(notifier(null, Instant.parse("2026-11-20T05:00:00Z")).announce(List.of(timed))).isEqualTo(1);
        discord.verify();
        assertThat(body(1).path("content").asString()).isEqualTo("림버스 컴퍼니 우편 보상을 지금 받을 수 있어요");

        // 시작이 6시간 안이면 첫 알림("…부터")이 겸한다: 한 번만
        LimbusRewardNotifier.Alert near = new LimbusRewardNotifier.Alert("5#0", null, "광기 ×300", null,
                Instant.parse("2026-11-20T08:00:00Z"), Instant.parse("2026-11-27T01:00:00Z"), "점검 안내", URL);
        discord.reset();
        expectPost();
        assertThat(notifier(null, Instant.parse("2026-11-20T03:00:00Z")).announce(List.of(timed, near))).isEqualTo(1);
        discord.verify();
        discord.reset();
        assertThat(notifier(null, Instant.parse("2026-11-20T08:30:00Z")).announce(List.of(timed, near))).isZero();
        discord.verify();
    }

    @Test
    void remindsOnceWhenTheDeadlineIsWithinADay() {
        expectPost();
        notifier(null, EVENING).announce(List.of(APOLOGY));
        discord.verify();
        discord.reset();

        // 마감 이틀 전 밤 11시: 아직
        assertThat(notifier(null, Instant.parse("2026-11-24T14:00:00Z")).announce(List.of(APOLOGY))).isZero();
        discord.verify();

        // 마감 하루 전 새벽에는 기다렸다가, 아침 9시 첫 확인에 한 번 더 알린다 (이제 받을 수 있으니 "부터"는 없다)
        assertThat(notifier(null, Instant.parse("2026-11-24T20:00:00Z")).announce(List.of(APOLOGY))).isZero();
        expectPost();
        assertThat(notifier(null, Instant.parse("2026-11-25T00:05:00Z")).announce(List.of(APOLOGY))).isEqualTo(1);
        discord.verify();
        assertThat(body(1).path("content").asString()).isEqualTo("림버스 컴퍼니 우편 보상 마감이 다가왔어요");
        assertThat(body(1).path("embeds").get(0).path("title").asString()).endsWith("사과 보상 마감 임박");
        assertThat(body(1).path("embeds").get(0).path("description").asString()).contains("11월 26일(목) 오전 10:00까지 게임에서 받기\n")
                .doesNotContain("부터");
        assertThat(body(1).path("allowed_mentions").has("roles")).isFalse();

        discord.reset();
        assertThat(notifier(null, Instant.parse("2026-11-25T10:00:00Z")).announce(List.of(APOLOGY))).isZero();
        // 기한이 지나면 아무것도 하지 않는다
        assertThat(notifier(null, Instant.parse("2026-11-26T01:00:00Z")).announce(List.of(APOLOGY))).isZero();
        discord.verify();
    }

    @Test
    void aNewRewardThatEndsWithinADayIsAnnouncedOnlyOnce() {
        LimbusRewardNotifier.Alert soon = new LimbusRewardNotifier.Alert("1#0", null, "광기 ×500", null, null,
                Instant.parse("2026-11-13T01:00:00Z"), "점검 연장 안내", URL);
        expectPost();
        assertThat(notifier(null, EVENING).announce(List.of(soon))).isEqualTo(1);
        discord.verify();
        // 이름이 없으면 공지 제목, 대상이 없으면 그 줄 없이
        assertThat(body(0).path("embeds").get(0).path("title").asString()).isEqualTo("점검 연장 안내");
        assertThat(body(0).path("embeds").get(0).path("description").asString())
                .isEqualTo("**광기 ×500**\n11월 13일(금) 오전 10:00까지 게임에서 받기");
        discord.reset();
        assertThat(notifier(null, EVENING.plus(Duration.ofHours(1))).announce(List.of(soon))).isZero();
        discord.verify();
        assertThat(notified.seen(LimbusRewardNotifier.SOURCE)).containsExactlyInAnyOrder("1#0", "1#0#ending");
    }

    @Test
    void waitsForMorning() {
        // 한국 시간 새벽 3시: 보내지 않고 기억도 하지 않는다
        assertThat(notifier(null, Instant.parse("2026-11-12T18:00:00Z")).announce(List.of(APOLOGY))).isZero();
        discord.verify();
        assertThat(notified.seen(LimbusRewardNotifier.SOURCE)).isEmpty();
        expectPost();
        assertThat(notifier(null, Instant.parse("2026-11-13T00:00:00Z")).announce(List.of(APOLOGY))).isEqualTo(1);
        discord.verify();
    }

    @Test
    void triesAgainWhenDiscordDoesNotTakeItAndNeverLogsTheWebhook(CapturedOutput output) {
        discord.expect(requestTo(WEBHOOK)).andRespond(withServerError());
        assertThat(notifier(null, EVENING).announce(List.of(APOLOGY))).isZero();
        discord.verify();
        assertThat(notified.seen(LimbusRewardNotifier.SOURCE)).isEmpty();
        discord.reset();
        expectPost();
        assertThat(notifier(null, EVENING).announce(List.of(APOLOGY))).isEqualTo(1);
        assertThat(output.getAll()).contains("discord limbus reward notification sent").doesNotContain("SECRET-TOKEN");
    }

    @Test
    void doesNothingWithoutAWebhookAndKeepsOddTextInert() {
        assertThat(notifier("", null, EVENING).announce(List.of(APOLOGY))).isZero();
        assertThat(notifier(null, EVENING).announce(List.of())).isZero();
        assertThat(notifier(null, EVENING).announce(null)).isZero();
        discord.verify();

        LimbusRewardNotifier.Alert odd = new LimbusRewardNotifier.Alert("2#0", "@everyone **[이벤트]**", "광기 ×1 _x_", "<@123> 모두",
                null, Instant.parse("2026-11-20T01:00:00Z"), "공지", "javascript:alert(1)");
        expectPost();
        notifier(null, EVENING).announce(List.of(odd));
        JsonNode embed = body(0).path("embeds").get(0);
        assertThat(embed.has("url")).isFalse();
        // 디스코드 꾸밈 기호는 그대로 보이게 (embed 안의 멘션은 누구도 부르지 않는다)
        assertThat(embed.path("description").asString()).startsWith("**광기 ×1 \\_x\\_**").contains("대상: <@123\\> 모두");
        assertThat(body(0).path("allowed_mentions").path("parse").isEmpty()).isTrue();
    }
}
