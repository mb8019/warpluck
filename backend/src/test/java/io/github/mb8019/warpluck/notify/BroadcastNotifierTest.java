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

import io.github.mb8019.warpluck.broadcast.Broadcast;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(OutputCaptureExtension.class)
class BroadcastNotifierTest {

    private static final String WEBHOOK = "https://discord.test/api/webhooks/123/SECRET-TOKEN-xyz";
    private static final String ROLES = "genshin=1564503327679582228, starrail=1564503917180485632, bluearchive=1564503953402765404";
    private static final Duration WINDOW = Duration.ofMinutes(30);
    /** 원신 7.2 특별 방송 (한국 시간 10월 23일 오후 9시) */
    private static final Instant START = Instant.parse("2026-10-23T12:00:00Z");
    private static final Broadcast GENSHIN = new Broadcast("genshin-7.2", "genshin", null, "7.2 버전 특별 방송", START, "https://hoyo.link/ytTbjVVwf",
            "https://www.hoyolab.com/article/47151000", Instant.parse("2026-10-21T04:00:04Z"));

    private final List<String> bodies = new ArrayList<>();
    private NotifiedNews notified;
    private MockRestServiceServer discord;
    private RestClient client;

    @BeforeEach
    void setUp() throws IOException {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                "jdbc:h2:mem:broadcast-" + UUID.randomUUID() + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "");
        JdbcClient jdbc = JdbcClient.create(dataSource);
        jdbc.sql(Files.readString(Path.of("src/main/resources/db/migration/V9__notified_news.sql"), StandardCharsets.UTF_8)).update();
        notified = new NotifiedNews(jdbc);
        RestClient.Builder builder = RestClient.builder();
        discord = MockRestServiceServer.bindTo(builder).build();
        client = builder.build();
    }

    private BroadcastNotifier notifier(String webhook, String roles, Instant now) {
        return new BroadcastNotifier(notified, client,
                new CodeNotifyProperties(webhook, roles, null, "0 0 9-23 * * *", "Asia/Seoul", Duration.ofSeconds(1), null), Clock.fixed(now, ZoneOffset.UTC),
                Duration.ZERO);
    }

    private void expectPost() {
        discord.expect(requestTo(WEBHOOK)).andExpect(request -> bodies.add(((MockClientHttpRequest) request).getBodyAsString()))
                .andRespond(withNoContent());
    }

    private static JsonNode json(String body) {
        return JsonMapper.shared().readTree(body);
    }

    @Test
    void announcesOnceWhenTheBroadcastStartsWithTheGamesRole(CapturedOutput output) {
        // 시작 전에는 보내지 않는다
        assertThat(notifier(WEBHOOK, ROLES, START.minusSeconds(60)).announce(List.of(GENSHIN), WINDOW)).isZero();
        discord.verify();

        expectPost();
        assertThat(notifier(WEBHOOK, ROLES, START.plusSeconds(40)).announce(List.of(GENSHIN), WINDOW)).isEqualTo(1);
        discord.verify();
        JsonNode body = json(bodies.getFirst());
        assertThat(body.path("username").asString()).isEqualTo("워프럭");
        assertThat(body.path("content").asString())
                .isEqualTo("<@&1564503327679582228> 원신 특별방송이 시작됐어요: 7.2 버전 특별 방송\nhttps://hoyo.link/ytTbjVVwf");
        // 그 역할만 부를 수 있다 (@everyone 같은 것은 막는다)
        assertThat(body.path("allowed_mentions").path("parse")).isEmpty();
        assertThat(body.path("allowed_mentions").path("roles").get(0).asString()).isEqualTo("1564503327679582228");
        assertThat(output.getAll()).contains("discord broadcast notification sent: genshin-7.2").doesNotContain("SECRET-TOKEN");

        // 다음 확인(1분 뒤)과 서버를 다시 켠 뒤에도 또 보내지 않는다
        discord.reset();
        assertThat(notifier(WEBHOOK, ROLES, START.plusSeconds(100)).announce(List.of(GENSHIN), WINDOW)).isZero();
        discord.verify();
    }

    @Test
    void skipsBroadcastsThatEndedLongAgoOrHaveNoTime() {
        Broadcast unknown = new Broadcast("genshin-7.3", "genshin", null, "7.3 버전 특별 방송", null, null, null, START);
        // 시작하고 30분이 지나면(서버가 꺼져 있었다) 알리지 않는다. 시각을 모르는 방송도 알리지 않는다
        assertThat(notifier(WEBHOOK, ROLES, START.plus(WINDOW)).announce(List.of(GENSHIN, unknown), WINDOW)).isZero();
        assertThat(notifier(WEBHOOK, ROLES, START).announce(List.of(unknown), WINDOW)).isZero();
        discord.verify();
    }

    @Test
    void triesAgainWhenDiscordDidNotTakeIt() {
        discord.expect(requestTo(WEBHOOK)).andRespond(withServerError());
        assertThat(notifier(WEBHOOK, ROLES, START.plusSeconds(10)).announce(List.of(GENSHIN), WINDOW)).isZero();
        discord.verify();

        discord.reset();
        expectPost();
        assertThat(notifier(WEBHOOK, ROLES, START.plusSeconds(70)).announce(List.of(GENSHIN), WINDOW)).isEqualTo(1);
        discord.verify();
    }

    @Test
    void sendsOneMessagePerBroadcastAndNamesTheBlueArchiveServer() {
        Broadcast kr = new Broadcast("bluearchive-kr-3568646-1", "bluearchive", "kr", "5주년 특별 생방송 (1일차)", START,
                "https://www.youtube.com/live/LHjOwvjrrVE", "https://forum.nexon.com/bluearchive/board_view?board=1039&thread=3568646", START);
        Broadcast jp = new Broadcast("bluearchive-jp-fes-5th-1", "bluearchive", "jp", "5th 페스 *DAY1*", START, null,
                "https://bluearchive.jp/news/newsJump/1", START);
        // 역할이 없는 게임은 부르지 않는다
        Broadcast zzz = new Broadcast("zzz-3.4", "zzz", null, "3.4 버전 특별 방송", START, "https://www.youtube.com/@ZZZ_KO", null, START);
        expectPost();
        expectPost();
        expectPost();
        assertThat(notifier(WEBHOOK, ROLES, START).announce(List.of(kr, jp, zzz), WINDOW)).isEqualTo(3);
        discord.verify();
        assertThat(bodies).extracting(body -> json(body).path("content").asString()).containsExactly(
                // 괄호도 이스케이프한다 (디스코드는 \\( 를 ( 로 보여 준다)
                "<@&1564503953402765404> 블루 아카이브 한섭 특별방송이 시작됐어요: 5주년 특별 생방송 \\(1일차\\)\nhttps://www.youtube.com/live/LHjOwvjrrVE",
                // 보러 가는 주소가 없으면 공지, 제목의 디스코드 서식 글자는 그대로 보이게 한다
                "<@&1564503953402765404> 블루 아카이브 일섭 페스 방송이 시작됐어요: 5th 페스 \\*DAY1\\*\nhttps://bluearchive.jp/news/newsJump/1",
                "젠레스 존 제로 특별방송이 시작됐어요: 3.4 버전 특별 방송\nhttps://www.youtube.com/@ZZZ_KO");
        assertThat(json(bodies.getLast()).path("allowed_mentions").has("roles")).isFalse();
    }

    @Test
    void doesNothingWithoutAWebhookOrWithOddEntries() {
        assertThat(notifier(null, ROLES, START).announce(List.of(GENSHIN), WINDOW)).isZero();
        assertThat(notifier("", ROLES, START).announce(List.of(GENSHIN), WINDOW)).isZero();
        assertThat(notifier(WEBHOOK, ROLES, START).announce(null, WINDOW)).isZero();
        // 모르는 게임, 너무 긴 id(DB 칸 40자)는 보내지 않는다
        Broadcast unknownGame = new Broadcast("x-1", "limbus", null, "x", START, null, null, START);
        Broadcast longId = new Broadcast("genshin-" + "9".repeat(40), "genshin", null, "x", START, null, null, START);
        assertThat(notifier(WEBHOOK, ROLES, START).announce(List.of(unknownGame, longId), WINDOW)).isZero();
        discord.verify();
    }

    @Test
    void leavesOutLinksThatAreNotHttps() {
        Broadcast odd = new Broadcast("starrail-4.8", "starrail", null, "4.8 버전 프리뷰 스페셜 프로그램", START, "javascript:alert(1)", null, START);
        expectPost();
        assertThat(notifier(WEBHOOK, ROLES, START).announce(List.of(odd), WINDOW)).isEqualTo(1);
        assertThat(json(bodies.getFirst()).path("content").asString())
                .isEqualTo("<@&1564503917180485632> 붕괴: 스타레일 특별방송이 시작됐어요: 4.8 버전 프리뷰 스페셜 프로그램");
    }
}
