package io.github.mb8019.warpluck.silverpalace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import io.github.mb8019.warpluck.broadcast.BroadcastProperties;
import io.github.mb8019.warpluck.notify.SilverPalaceRewardNotifier;
import io.github.mb8019.warpluck.silverpalace.SilverPalaceRewardList.Reward;

class SilverPalaceRewardServiceTest {

    private static final Instant NOW = Instant.parse("2027-01-01T12:00:00Z");
    private static final String URL = "https://yt.test/channel/UC53zdVfeiX0CSqm-pwol-3A/posts?hl=en&gl=US";

    private final Clock clock = mock(Clock.class);
    private final SilverPalaceRewardNotifier notifier = mock(SilverPalaceRewardNotifier.class);
    private final BroadcastProperties youtube = mock(BroadcastProperties.class);
    private final SilverPalaceRewardStore store = new SilverPalaceRewardStore(database());
    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

    private static JdbcClient database() {
        JdbcClient jdbc = JdbcClient.create(new DriverManagerDataSource(
                "jdbc:h2:mem:sp-posts-" + UUID.randomUUID() + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", ""));
        try {
            jdbc.sql(Files.readString(Path.of("src/main/resources/db/migration/V16__silverpalace_reward.sql"), StandardCharsets.UTF_8)).update();
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        return jdbc;
    }

    private SilverPalaceRewardService service(boolean enabled, boolean alerts) {
        when(clock.instant()).thenReturn(NOW);
        when(youtube.youtubeUrl()).thenReturn("https://yt.test/");
        when(youtube.youtubeChannels()).thenReturn(Map.of("silverpalace", SilverPalacePostsTest.CHANNEL));
        return new SilverPalaceRewardService(builder.build(), new SilverPalaceRewardProperties(enabled, alerts, null, null), youtube, notifier, store, clock);
    }

    private static String page() throws IOException {
        return Files.readString(Path.of("src/test/resources/silverpalace/posts.html"), StandardCharsets.UTF_8);
    }

    private void ok() throws IOException {
        server.reset();
        server.expect(requestTo(URL)).andRespond(withSuccess(page(), MediaType.TEXT_HTML));
    }

    @Test
    void keepsTheListWhenYoutubeFailsAndDropsWhatEnded() throws IOException {
        SilverPalaceRewardService service = service(true, true);
        assertThat(service.rewards()).isEqualTo(new SilverPalaceRewardList(List.of(), null, false));
        ok();
        service.tick();
        server.verify();
        verify(notifier).announce(argThat(alerts -> alerts.size() == 4));
        // 기한이 없는 글은 올라온 지 14일까지만 (12월 18일 글은 막 지났다)
        assertThat(service.rewards().rewards()).extracting(Reward::kind).containsExactly("mail", "event", "mail", "mail");
        assertThat(service.rewards().stale()).isFalse();

        // 30분 안에는 다시 묻지 않는다
        server.reset();
        when(clock.instant()).thenReturn(NOW.plus(Duration.ofMinutes(29)));
        service.tick();
        server.verify();

        // 못 받으면 예전 목록을 지키고 stale로 알린다
        server.expect(requestTo(URL)).andRespond(withServerError());
        when(clock.instant()).thenReturn(Instant.parse("2027-01-13T20:00:00Z"));
        service.tick();
        server.verify();
        assertThat(service.rewards().stale()).isTrue();
        assertThat(service.rewards().checkedAt()).isEqualTo(NOW);
        // 가벼운 여행 가이드(1월 14일 03:59:59 서버 시간)와 기한 없는 글은 빠졌다
        assertThat(service.rewards().rewards()).extracting(Reward::title).containsExactly("Recent Issue Fixes and Additional Compensation",
                "Silver Palace: A Letter from Silver Studio");
    }

    @Test
    void waitsWhenYoutubeAsksToVerify() throws IOException {
        SilverPalaceRewardService service = service(true, false);
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.FOUND));
        service.tick();
        server.reset();
        when(clock.instant()).thenReturn(NOW.plus(Duration.ofHours(5)));
        service.tick();
        server.verify();
        ok();
        when(clock.instant()).thenReturn(NOW.plus(Duration.ofHours(6)));
        service.tick();
        server.verify();
        assertThat(service.rewards().rewards()).isNotEmpty();
        // 알림을 끄면 디스코드로 넘기지 않는다
        verify(notifier, never()).announce(any());
    }

    @Test
    void offMeansNoRequests() {
        SilverPalaceRewardService service = service(false, true);
        service.tick();
        server.verify();
        verify(notifier, never()).announce(any());
    }

    private static Reward reward(String id, String postedAt, String until) {
        return new Reward(id, "mail", id, List.of("온스"), List.of(), Instant.parse(postedAt), null, until == null ? null : Instant.parse(until), null);
    }

    @Test
    void datedRewardsSurviveBeingPushedOffThePage() {
        Reward seen = reward("seen", "2027-01-08T10:00:00Z", null);
        List<Reward> merged = SilverPalaceRewardService.merge(List.of(
                // 지난번 어림이 더 이르면 그것을 쓴다
                reward("seen", "2027-01-08T02:00:00Z", null),
                // 페이지에 없는 글: 기한이 있으면 지키고 없으면 뺀다
                reward("pushed", "2027-01-01T00:00:00Z", "2027-01-25T00:00:00Z"),
                reward("undated", "2027-01-01T00:00:00Z", null),
                // 페이지에 있는데 이제 보상 글이 아니다 = 고친 글
                reward("edited", "2027-01-07T00:00:00Z", "2027-01-25T00:00:00Z")), new SilverPalacePosts.Page(List.of(seen), Set.of("seen", "edited")));
        assertThat(merged).extracting(Reward::id).containsExactly("seen", "pushed");
        assertThat(merged.get(0).postedAt()).isEqualTo("2027-01-08T02:00:00Z");
    }

    @Test
    void aRestartDoesNotForgetDatedRewards() {
        Reward pushed = new Reward("Ugkx_pushed0", "mail", "Gift", List.of("온스 ×1"), List.of(), NOW, null, Instant.parse("2027-01-25T00:00:00Z"), "https://www.youtube.com/post/Ugkx_pushed0");
        store.save(List.of(pushed, reward("ended", "2026-12-01T00:00:00Z", "2026-12-31T00:00:00Z"), reward("undated", "2027-01-01T00:00:00Z", null)), NOW);
        assertThat(store.load(NOW)).containsExactly(pushed);
        // 다시 켠 서버: 첫 확인에 유튜브를 못 받아도 알림에는 넘긴다
        SilverPalaceRewardService service = service(true, true);
        server.expect(requestTo(URL)).andRespond(withServerError());
        service.tick();
        verify(notifier).announce(argThat(alerts -> alerts.size() == 1 && alerts.get(0).id().equals("Ugkx_pushed0")));
        // 같은 것을 다시 적고(고친 기한), 빠진 것은 지운다
        store.save(List.of(reward("Ugkx_pushed0", "2027-01-01T00:00:00Z", "2027-02-01T00:00:00Z")), NOW);
        assertThat(store.load(NOW)).singleElement().satisfies(r -> assertThat(r.until()).isEqualTo("2027-02-01T00:00:00Z"));
        store.save(List.of(), NOW);
        assertThat(store.load(NOW)).isEmpty();
    }
}
