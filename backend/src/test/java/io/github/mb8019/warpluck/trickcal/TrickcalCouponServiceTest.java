package io.github.mb8019.warpluck.trickcal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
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
import io.github.mb8019.warpluck.codes.RedeemCodes;
import io.github.mb8019.warpluck.trickcal.TrickcalCoupons.Coupon;

class TrickcalCouponServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-31T12:00:00Z");
    private static final String URL = "https://yt.test/channel/UCI37oS0O5OlmQNeiyIywEAQ/posts?hl=en&gl=US";
    private static final String EMPTY = "var ytInitialData = {\"backstagePostRenderer\":{\"postId\":\"UgkxOTHER0000\",\"contentText\":{\"runs\":[{\"text\":\"웹툰\"}]}}};</script>";

    private final Clock clock = mock(Clock.class);
    private final BroadcastProperties youtube = mock(BroadcastProperties.class);
    private final TrickcalCouponStore store = new TrickcalCouponStore(database());
    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

    private static JdbcClient database() {
        JdbcClient jdbc = JdbcClient.create(new DriverManagerDataSource(
                "jdbc:h2:mem:trickcal-" + UUID.randomUUID() + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", ""));
        try {
            jdbc.sql(Files.readString(Path.of("src/main/resources/db/migration/V17__trickcal_coupon.sql"), StandardCharsets.UTF_8)).update();
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        return jdbc;
    }

    private TrickcalCouponService service(boolean enabled) {
        when(youtube.youtubeUrl()).thenReturn("https://yt.test/");
        return new TrickcalCouponService(builder.build(), new TrickcalProperties(enabled, TrickcalCouponsTest.CHANNEL, "http://coupon.test", null, null), youtube,
                store, clock);
    }

    private void at(Instant now) {
        when(clock.instant()).thenReturn(now);
    }

    private void page(String body) {
        server.reset();
        server.expect(requestTo(URL)).andRespond(withSuccess(body, new MediaType("text", "html", StandardCharsets.UTF_8)));
    }

    private static List<String> codes(TrickcalCouponService service) {
        return service.codes().codes().stream().map(RedeemCodes.Code::code).toList();
    }

    @Test
    void keepsCouponsPushedOffThePageUntilTheyEndEvenAfterARestart() throws IOException {
        at(NOW);
        TrickcalCouponService service = service(true);
        assertThat(service.codes()).isEqualTo(new RedeemCodes("trickcal", true, List.of(), null, false));
        page(TrickcalCouponsTest.page());
        service.tick();
        server.verify();
        assertThat(codes(service)).containsExactly("NEWYEARGIFT", "SANTACUAYO");
        RedeemCodes.Code first = service.codes().codes().getFirst();
        assertThat(first.redeemUrl()).isEqualTo("http://coupon.test");
        assertThat(first.noticeUrl()).startsWith("https://www.youtube.com/post/Ugkx6");

        // 30분 안에는 다시 묻지 않는다
        server.reset();
        at(NOW.plus(Duration.ofMinutes(29)));
        service.tick();
        server.verify();

        // 두 글이 페이지에서 밀려나도 남고, 기한이 지난 것만 빠진다
        at(NOW.plus(Duration.ofHours(4)));
        page(EMPTY);
        service.tick();
        server.verify();
        assertThat(codes(service)).containsExactly("NEWYEARGIFT");

        // 서버를 다시 켠 뒤 유튜브를 못 받아도 적어 둔 것이 있다
        TrickcalCouponService restarted = service(true);
        server.reset();
        server.expect(requestTo(URL)).andRespond(withServerError());
        restarted.tick();
        assertThat(codes(restarted)).containsExactly("NEWYEARGIFT");
        assertThat(restarted.codes().checkedAt()).isEqualTo(NOW.plus(Duration.ofHours(4)));
        assertThat(restarted.codes().stale()).isTrue();
        at(Instant.parse("2027-01-14T01:59:59Z"));
        assertThat(codes(restarted)).containsExactly("NEWYEARGIFT");
        at(Instant.parse("2027-01-14T02:00:00Z"));
        assertThat(codes(restarted)).isEmpty();
    }

    @Test
    void keepsTheListWhenYoutubeFailsAndWaitsWhenItAsksToVerify() throws IOException {
        at(NOW);
        TrickcalCouponService service = service(true);
        page(TrickcalCouponsTest.page());
        service.tick();
        at(NOW.plus(Duration.ofMinutes(31)));
        server.reset();
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.FOUND));
        service.tick();
        server.verify();
        assertThat(service.codes().stale()).isTrue();
        assertThat(codes(service)).hasSize(2);
        server.reset();
        at(NOW.plus(Duration.ofHours(6)));
        service.tick();
        server.verify();
    }

    @Test
    void offMeansNoRequests() {
        at(NOW);
        service(false).tick();
        server.verify();
    }

    @Test
    void anEditedPostDropsItsCouponAndKeepsTheEarliestDate() {
        Coupon old = new Coupon("ABCD", List.of(), NOW.plusSeconds(99), "UgkxA", "u", NOW.minusSeconds(500));
        assertThat(TrickcalCouponService.merge(List.of(old), List.of(), Set.of("UgkxA"))).isEmpty();
        assertThat(TrickcalCouponService.merge(List.of(old), List.of(), Set.of("UgkxB"))).containsExactly(old);
        Coupon again = new Coupon("ABCD", List.of("엘리프"), NOW.plusSeconds(200), "UgkxA", "u", NOW);
        assertThat(TrickcalCouponService.merge(List.of(old), List.of(again), Set.of("UgkxA")))
                .containsExactly(new Coupon("ABCD", List.of("엘리프"), NOW.plusSeconds(200), "UgkxA", "u", NOW.minusSeconds(500)));
    }

    @Test
    void aReminderWithOnlyTheCodeKeepsWhatTheFirstPostSaid() {
        Coupon full = new Coupon("ABCD", List.of("엘리프"), NOW.plusSeconds(99), "UgkxA", "u", NOW.minusSeconds(500));
        Coupon bare = new Coupon("ABCD", List.of(), null, "UgkxB", "v", NOW);
        assertThat(TrickcalCouponService.merge(List.of(full), List.of(bare), Set.of("UgkxB")))
                .containsExactly(new Coupon("ABCD", List.of("엘리프"), NOW.plusSeconds(99), "UgkxB", "v", NOW.minusSeconds(500)));
    }

    @Test
    void undatedCouponsLastTwoWeeks() {
        at(NOW);
        TrickcalCouponService service = service(true);
        page("var ytInitialData = {\"backstagePostRenderer\":{\"postId\":\"UgkxUNDATED00\",\"publishedTimeText\":{\"runs\":[{\"text\":\"1 day ago\"}]},"
                + "\"contentText\":{\"runs\":[{\"text\":\"깜짝 쿠폰\\n쿠폰코드 : SURPRISE\"}]}}};</script>");
        service.tick();
        assertThat(service.codes().codes()).singleElement().satisfies(code -> assertThat(code.expiresAt()).isNull());
        at(NOW.plus(Duration.ofDays(12)));
        assertThat(store.load(clock.instant())).hasSize(1);
        assertThat(codes(service)).containsExactly("SURPRISE");
        at(NOW.plus(Duration.ofDays(13)));
        assertThat(codes(service)).isEmpty();
    }
}
