package io.github.mb8019.warpluck.bluearchive;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class MollulogFutureServiceTest {

    private static final String URL = "https://mollulog.test/futures.data";
    static final BlueArchiveProperties PROPERTIES = new BlueArchiveProperties(true, "https://forum.test", List.of("1039", "1018"),
            Duration.ofDays(60), Duration.ofDays(30), URL, Duration.ofMinutes(30), Duration.ofHours(1), Duration.ofMinutes(5),
            Duration.ofSeconds(1), "https://images.test/students/collection/");

    /**
     * 몰루로그 미래시 데이터와 같은 모양(turbo-stream)의 작은 예 (test/resources/bluearchive/futures.data):
     * 복각 이벤트(한정 모집 둘, 무료 100회 모집, 학생 번호 하나는 잘못된 값), 제약해제결전, 끝나는 날이 없는 상설 이벤트(스포일러).
     * 둘째 줄은 늦게 오는 값(Promise)이라 쓰지 않는다
     */
    static byte[] payload() throws IOException {
        try (InputStream in = MollulogFutureServiceTest.class.getResourceAsStream("/bluearchive/futures.data")) {
            return in.readAllBytes();
        }
    }

    private MockRestServiceServer server;
    private MollulogFutureService service;
    private final MutableClock clock = new MutableClock(Instant.parse("2026-10-26T09:00:00Z"));

    static final class MutableClock extends Clock {
        Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        service = new MollulogFutureService(builder.build(), PROPERTIES, clock);
    }

    /** 몰루로그는 charset 없이 text/x-script로 보낸다: 바이트를 UTF-8로 읽어야 한글이 깨지지 않는다 */
    private void respond() throws IOException {
        server.expect(requestTo(URL)).andRespond(withSuccess(payload(), MediaType.parseMediaType("text/x-script")));
    }

    private static final String HIGHLANDER = "하이랜더 철도 폭주 사건\n~그리고 기차는 없었다~";

    @Test
    void readsTheScheduleInStartOrder() throws IOException {
        respond();

        FutureSchedule schedule = service.schedule();

        server.verify();
        assertThat(schedule.checkedAt()).isEqualTo(clock.now);
        assertThat(schedule.stale()).isFalse();
        assertThat(schedule.contents()).extracting(FutureSchedule.Content::name).containsExactly(HIGHLANDER, "호드", "Say-Bing!");
        FutureSchedule.Content event = schedule.contents().getFirst();
        assertThat(event.id()).isEqualTo("hikari-rerun");
        assertThat(event.type()).isEqualTo("event");
        assertThat(event.runType()).isEqualTo("rerun");
        assertThat(event.raidType()).isNull();
        assertThat(event.confirmed()).isFalse();
        assertThat(event.spoiler()).isFalse();
        assertThat(event.tags()).containsExactly("recruit_free_100");
        // 학생 번호는 숫자일 때만 쓴다 (아이콘 파일 이름이 된다)
        assertThat(event.recruitments()).containsExactly(
                new FutureSchedule.Recruitment("limited", true, true, "히카리", "10069", Instant.parse("2026-10-27T02:00:00Z"),
                        Instant.parse("2026-11-10T02:00:00Z")),
                new FutureSchedule.Recruitment("limited", true, true, "노조미", null, Instant.parse("2026-10-27T02:00:00Z"),
                        Instant.parse("2026-11-10T02:00:00Z")));
        FutureSchedule.Content raid = schedule.contents().get(1);
        assertThat(raid.raidType()).isEqualTo("unlimit");
        assertThat(raid.confirmed()).isTrue();
        FutureSchedule.Content permanent = schedule.contents().get(2);
        assertThat(permanent.endAt()).isNull();
        assertThat(permanent.spoiler()).isTrue();
    }

    @Test
    void servesTheSavedScheduleToThePageAndRefreshesInTheBackground() throws IOException {
        java.util.Queue<Runnable> queued = new java.util.ArrayDeque<>();
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        service = new MollulogFutureService(builder.build(), PROPERTIES, clock, queued::add);
        respond();
        assertThat(service.scheduleForPage().contents()).hasSize(3);
        server.verify();

        Instant first = clock.now;
        clock.now = clock.now.plus(Duration.ofMinutes(61));
        server.reset();
        respond();
        // 오래된 미래시를 바로 주고 뒤에서 받는다
        assertThat(service.scheduleForPage().checkedAt()).isEqualTo(first);
        assertThat(queued).hasSize(1);
        queued.poll().run();
        server.verify();
        assertThat(service.scheduleForPage().checkedAt()).isEqualTo(clock.now);
    }

    @Test
    void warmsUpInTheBackgroundOnStart() throws IOException {
        java.util.Queue<Runnable> queued = new java.util.ArrayDeque<>();
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        service = new MollulogFutureService(builder.build(), PROPERTIES, clock, queued::add);
        respond();
        service.warmUp();
        assertThat(queued).hasSize(1);
        queued.poll().run();
        server.verify();
        assertThat(service.scheduleForPage().contents()).hasSize(3);
    }

    @Test
    void reusesTheScheduleUntilRefresh() throws IOException {
        respond();
        service.schedule();

        clock.now = clock.now.plus(Duration.ofMinutes(50));
        assertThat(service.schedule().contents()).hasSize(3);

        // 1시간 안에는 다시 묻지 않는다
        server.verify();
    }

    @Test
    void dropsFinishedContentsEvenWhenItCannotRefresh() throws IOException {
        respond();
        service.schedule();
        server.verify();
        server.reset();
        server.expect(ExpectedCount.manyTimes(), requestTo(URL)).andRespond(withServerError());

        // 호드가 끝난 뒤: 다시 받지 못해도 끝난 일정은 뺀다
        clock.now = Instant.parse("2026-11-09T20:00:00Z");
        FutureSchedule schedule = service.schedule();
        assertThat(schedule.stale()).isTrue();
        assertThat(schedule.contents()).extracting(FutureSchedule.Content::name).containsExactly(HIGHLANDER, "Say-Bing!");

        // 끝나는 날이 없는 상설 이벤트는 시작할 때까지만 보여 준다 (몰루로그와 같다)
        clock.now = Instant.parse("2027-01-05T01:00:00Z");
        assertThat(service.schedule().contents()).extracting(FutureSchedule.Content::name).containsExactly("Say-Bing!");
        clock.now = Instant.parse("2027-01-05T03:00:00Z");
        assertThat(service.schedule().contents()).isEmpty();
    }

    @Test
    void waitsBeforeAskingAgainAfterAFailure() throws IOException {
        respond();
        service.schedule();
        server.verify();
        server.reset();
        server.expect(requestTo(URL)).andRespond(withServerError());

        clock.now = clock.now.plus(Duration.ofHours(2));
        assertThat(service.schedule().stale()).isTrue();
        // 실패한 뒤 retryAfter(5분) 동안은 다시 묻지 않는다
        clock.now = clock.now.plus(Duration.ofMinutes(1));
        assertThat(service.schedule().stale()).isTrue();
        server.verify();
    }

    @Test
    void reportsNothingWhenTheDataHasAnotherShape() {
        server.expect(requestTo(URL)).andRespond(withSuccess("<html>점검 중</html>", MediaType.TEXT_HTML));

        FutureSchedule schedule = service.schedule();

        assertThat(schedule.checkedAt()).isNull();
        assertThat(schedule.contents()).isEmpty();
    }

    @Test
    void rejectsBrokenOrLoopingReferences() {
        assertThatThrownBy(() -> TurboStream.decode("[{\"_1\":9},\"key\"]")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TurboStream.decode("{}")).isInstanceOf(IllegalArgumentException.class);
        // 0번이 자기 자신을 가리키면 끝없이 돈다
        assertThatThrownBy(() -> TurboStream.decode("[{\"_1\":0},\"self\"]")).isInstanceOf(IllegalArgumentException.class);
        assertThat(TurboStream.decode("[[1,2],\"a\",[\"D\",1700000000000]]").toString()).isEqualTo("[\"a\",1700000000000]");
    }
}
