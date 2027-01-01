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
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class SilverPalaceRewardNotifierTest {

    private static final String WEBHOOK = "https://discord.test/api/webhooks/123/SECRET-TOKEN-xyz";
    private static final String ROLE = "1489852486943506533";
    /** 한국 시간 2027년 1월 1일 밤 9시 */
    private static final Instant NOW = Instant.parse("2027-01-01T12:00:00Z");
    private static final SilverPalaceRewardNotifier.Alert SORRY = new SilverPalaceRewardNotifier.Alert("Ugkx_bFhMiwXvvv3IM1Y4e-Z3TkeKSsC_9Vu", "mail",
            "Recent Issue Fixes and Additional Compensation", List.of("리액터 결정 ×300", "안정제 ×15"), List.of(), NOW.minus(Duration.ofDays(1)),
            Instant.parse("2026-12-31T07:00:00Z"), Instant.parse("2027-01-24T21:59:00Z"), "https://www.youtube.com/post/Ugkx_bFhMiwXvvv3IM1Y4e-Z3TkeKSsC_9Vu");

    private final List<String> bodies = new ArrayList<>();
    private NotifiedNews notified;
    private MockRestServiceServer discord;
    private RestClient client;

    @BeforeEach
    void setUp() throws IOException {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                "jdbc:h2:mem:sp-rewards-" + UUID.randomUUID() + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "");
        JdbcClient jdbc = JdbcClient.create(dataSource);
        // 실제 마이그레이션 SQL로 표를 만든다
        jdbc.sql(Files.readString(Path.of("src/main/resources/db/migration/V9__notified_news.sql"), StandardCharsets.UTF_8)).update();
        notified = new NotifiedNews(jdbc);
        RestClient.Builder builder = RestClient.builder();
        discord = MockRestServiceServer.bindTo(builder).build();
        client = builder.build();
    }

    private int announce(Instant now, SilverPalaceRewardNotifier.Alert... alerts) {
        return new SilverPalaceRewardNotifier(notified, client,
                new CodeNotifyProperties(WEBHOOK, "silverpalace=" + ROLE, null, "0 0 9-23 * * *", "Asia/Seoul", Duration.ofSeconds(1), null),
                Clock.fixed(now, ZoneOffset.UTC), Duration.ZERO).announce(List.of(alerts));
    }

    private void expectPost() {
        discord.expect(requestTo(WEBHOOK)).andExpect(request -> bodies.add(((MockClientHttpRequest) request).getBodyAsString()))
                .andRespond(withNoContent());
    }

    private JsonNode body(int index) {
        return JsonMapper.shared().readTree(bodies.get(index));
    }

    @Test
    void announcesOnceAndAgainBeforeItEnds() {
        expectPost();
        assertThat(announce(NOW, SORRY)).isEqualTo(1);
        JsonNode body = body(0);
        assertThat(body.path("content").asString()).isEqualTo("<@&" + ROLE + "> 실버 팰리스 우편 보상 소식이 올라왔어요");
        JsonNode embed = body.path("embeds").get(0);
        assertThat(embed.path("title").asString()).isEqualTo("Recent Issue Fixes and Additional Compensation");
        assertThat(embed.path("url").asString()).isEqualTo("https://www.youtube.com/post/Ugkx_bFhMiwXvvv3IM1Y4e-Z3TkeKSsC_9Vu");
        assertThat(embed.path("description").asString()).isEqualTo("**리액터 결정 ×300 · 안정제 ×15**\n1월 25일(월) 오전 6:59까지");
        assertThat(body.path("allowed_mentions").path("parse").isEmpty()).isTrue();

        // 같은 글은 다시 보내지 않는다
        discord.reset();
        assertThat(announce(NOW.plus(Duration.ofDays(5)), SORRY)).isZero();
        // 마감 하루 전 아침에 한 번 더
        expectPost();
        Instant dayBefore = Instant.parse("2027-01-24T00:00:00Z");
        assertThat(announce(dayBefore, SORRY)).isEqualTo(1);
        assertThat(body(1).path("content").asString()).endsWith("실버 팰리스 우편 보상 마감이 다가왔어요");
        assertThat(announce(dayBefore.plus(Duration.ofHours(1)), SORRY)).isZero();
        discord.verify();
    }

    @Test
    void oldPostsAreRememberedButNotSent() {
        SilverPalaceRewardNotifier.Alert old = new SilverPalaceRewardNotifier.Alert("Ugkx_old0000", "mail", "Gift", List.of("온스 ×1"), List.of(),
                NOW.minus(Duration.ofDays(13)), null, null, null);
        assertThat(announce(NOW, old)).isZero();
        assertThat(notified.seen(SilverPalaceRewardNotifier.SOURCE)).containsExactly("Ugkx_old0000");
        discord.verify();
    }

    @Test
    void waitsForTheMorningAndRetriesAfterAFailure() {
        assertThat(announce(Instant.parse("2027-01-01T23:59:00Z"), SORRY)).isZero();
        discord.expect(requestTo(WEBHOOK)).andRespond(withServerError());
        assertThat(announce(Instant.parse("2027-01-02T00:00:00Z"), SORRY)).isZero();
        assertThat(notified.seen(SilverPalaceRewardNotifier.SOURCE)).isEmpty();
        discord.reset();
        expectPost();
        assertThat(announce(Instant.parse("2027-01-02T00:05:00Z"), SORRY)).isEqualTo(1);
        discord.verify();
    }

    @Test
    void codesAndUndatedPosts() {
        SilverPalaceRewardNotifier.Alert code = new SilverPalaceRewardNotifier.Alert("Ugkx_code000", "code", "Code @everyone", List.of(),
                List.of("SILVERGIFT2027"), NOW, null, null, "javascript:alert(1)");
        expectPost();
        assertThat(announce(NOW, code)).isEqualTo(1);
        assertThat(body(0).path("content").asString()).endsWith("실버 팰리스 리딤코드 소식이 올라왔어요");
        JsonNode embed = body(0).path("embeds").get(0);
        assertThat(embed.path("description").asString()).isEqualTo("코드 **SILVERGIFT2027**\n기한은 글에 적혀 있지 않아요");
        assertThat(embed.has("url")).isFalse();
    }
}
