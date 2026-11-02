package io.github.mb8019.warpluck.bluearchive;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class StudentImagesTest {

    private static final String BASE = "https://images.test/students/collection/";
    private static final Instant NOW = Instant.parse("2026-10-31T03:00:00Z");

    private MockRestServiceServer server;
    private RestClient client;
    private final MollulogFutureService futures = mock(MollulogFutureService.class);
    private Instant now = NOW;
    private final Clock clock = new Clock() {
        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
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
        // 미래시에 새 학생 라나(26017)와 이미 아이콘이 있는 학생이 나온다
        when(futures.scheduleForPage()).thenReturn(new FutureSchedule(List.of(new FutureSchedule.Content("1", "할로윈 이벤트", "event", null, "first",
                NOW, null, false, false, List.of(), List.of(
                        new FutureSchedule.Recruitment("limited", true, false, "라나", "26017", NOW, null),
                        new FutureSchedule.Recruitment("usual", true, false, "아직 번호 없는 학생", null, NOW, null),
                        new FutureSchedule.Recruitment("limited", true, false, "히후미(레이싱)", "10153", NOW, null)))),
                NOW, false));
    }

    private StudentImages images(boolean enabled, String base) {
        return new StudentImages(client, futures, new BlueArchiveProperties(enabled, "https://forum.test", List.of("1039"), Duration.ofDays(60),
                Duration.ofDays(30), "https://mollulog.test/futures.data", Duration.ofMinutes(30), Duration.ofHours(1), Duration.ofMinutes(5),
                Duration.ofSeconds(1), base), clock);
    }

    /** RIFF....WEBP 로 시작하는 작은 webp 흉내 */
    private static byte[] webp(int size) {
        byte[] body = new byte[size];
        System.arraycopy("RIFF".getBytes(StandardCharsets.US_ASCII), 0, body, 0, 4);
        System.arraycopy("WEBP".getBytes(StandardCharsets.US_ASCII), 0, body, 8, 4);
        Arrays.fill(body, 12, size, (byte) 7);
        return body;
    }

    @Test
    void fetchesANewStudentsPictureOnceAndKeepsIt() {
        server.expect(ExpectedCount.once(), requestTo(BASE + "26017.webp")).andRespond(withSuccess(webp(2000), MediaType.parseMediaType("image/webp")));
        StudentImages images = images(true, BASE);

        assertThat(images.image("26017")).hasValueSatisfying(body -> assertThat(body).hasSize(2000));
        // 두 번째부터는 다시 받지 않는다
        assertThat(images.image("26017")).isPresent();
        server.verify();
    }

    @Test
    void onlyFetchesStudentsThatAreInTheFutures() {
        StudentImages images = images(true, BASE);

        // 미래시에 없는 번호, 번호 모양이 아닌 값은 바깥에 묻지 않는다 (아무 그림이나 대신 받아 주지 않는다)
        for (String id : new String[] {"99999", "../../etc/passwd", "26017.webp", "1", "1234567", "", null}) {
            assertThat(images.image(id)).isEmpty();
        }
        server.verify();
    }

    @Test
    void waitsBeforeAskingAgainAfterAFailure() {
        server.expect(requestTo(BASE + "10153.webp")).andRespond(withResourceNotFound());
        server.expect(requestTo(BASE + "10153.webp")).andRespond(withSuccess(webp(500), MediaType.parseMediaType("image/webp")));
        StudentImages images = images(true, BASE);

        assertThat(images.image("10153")).isEmpty();
        // retryAfter(5분) 안에는 다시 묻지 않는다
        now = NOW.plus(Duration.ofMinutes(4));
        assertThat(images.image("10153")).isEmpty();
        now = NOW.plus(Duration.ofMinutes(6));
        assertThat(images.image("10153")).isPresent();
        server.verify();
    }

    @Test
    void rejectsWhatIsNotASmallWebpPicture() {
        server.expect(requestTo(BASE + "26017.webp")).andRespond(withSuccess("<html>not found</html>", MediaType.TEXT_HTML));
        server.expect(requestTo(BASE + "10153.webp")).andRespond(withSuccess(webp(StudentImages.MAX_BYTES + 10), MediaType.parseMediaType("image/webp")));
        StudentImages images = images(true, BASE);

        assertThat(images.image("26017")).isEmpty();
        assertThat(images.image("10153")).isEmpty();
        server.verify();

        assertThat(StudentImages.isWebp(webp(13))).isTrue();
        assertThat(StudentImages.isWebp(webp(12))).isFalse();
        assertThat(StudentImages.isWebp(null)).isFalse();
    }

    @Test
    void doesNothingWhenTurnedOffOrMisconfigured() {
        server.reset();
        assertThat(images(false, BASE).image("26017")).isEmpty();
        assertThat(images(true, "ftp://images.test/").image("26017")).isEmpty();
        assertThat(images(true, null).image("26017")).isEmpty();
        server.verify();
    }

    @Test
    void treatsServerErrorsAsMissing() {
        server.expect(requestTo(BASE + "26017.webp")).andRespond(withServerError());
        assertThat(images(true, "https://images.test/students/collection").image("26017")).isEmpty();
        server.verify();
    }
}
