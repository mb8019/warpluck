package io.github.mb8019.warpluck.maplestory;

import static io.github.mb8019.warpluck.maplestory.NexonStarforceTest.attempt;
import static io.github.mb8019.warpluck.maplestory.NexonStarforceTest.page;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import io.github.mb8019.warpluck.config.UserFacingException;

@ExtendWith(OutputCaptureExtension.class)
class StarforceHistoryServiceTest {

    private static final String API = "https://nexon.test";
    private static final String PATH = API + "/maplestory/v1/history/starforce?count=1000&";
    private static final String KEY = "test_visitor0123456789abcdefSECRET";
    private static final LocalDate DAY = LocalDate.of(2026, 11, 30);

    private MockRestServiceServer nexon;
    private StarforceHistoryService service;
    private final List<Long> pauses = new ArrayList<>();

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        nexon = MockRestServiceServer.bindTo(builder).build();
        service = new StarforceHistoryService(builder.build(), properties(true), Clock.fixed(Instant.parse("2026-12-01T16:00:00Z"), ZoneOffset.UTC), pauses::add);
    }

    private static MapleProperties properties(boolean enabled) {
        // 서버의 키는 없어도 된다
        return new MapleProperties(enabled, API, "", 600, Duration.ofMinutes(30), Duration.ofMinutes(5), Duration.ofSeconds(1));
    }

    private void expect(String query, String body) {
        nexon.expect(ExpectedCount.once(), requestTo(PATH + query)).andExpect(header("x-nxopen-api-key", KEY)).andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }

    private void expectError(String query, HttpStatus status, String name) {
        nexon.expect(ExpectedCount.once(), requestTo(PATH + query)).andRespond(withStatus(status).contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":{\"name\":\"" + name + "\",\"message\":\"key " + KEY + " refused\"}}"));
    }

    @Test
    void todayIsTheKoreanDate() {
        // UTC로 12월 1일 16시는 한국의 12월 2일 새벽 1시
        assertThat(service.today()).isEqualTo(LocalDate.of(2026, 12, 2));
    }

    @Test
    void readsEachDayAndFollowsTheCursor() {
        expect("date=2026-11-29", page(null));
        expect("date=2026-11-30", page("abc123", attempt(17, 18, "성공"), attempt(17, 17, "실패(유지)")));
        expect("cursor=abc123", page(null, attempt(16, 17, "성공")));
        StarforceHistory history = service.history(KEY, DAY.minusDays(1), DAY);
        nexon.verify();
        assertThat(history.from()).isEqualTo("2026-11-29");
        assertThat(history.to()).isEqualTo("2026-11-30");
        assertThat(history.attempts()).extracting(StarforceHistory.Attempt::before).containsExactly(17, 17, 16);
        assertThat(history.truncated()).isFalse();
        assertThat(history.unread()).isZero();
        // 요청 사이마다 쉰다 (첫 요청 앞에서는 쉬지 않는다)
        assertThat(pauses).containsExactly(StarforceHistoryService.GAP_MILLIS, StarforceHistoryService.GAP_MILLIS);
    }

    @Test
    void stopsWhenADayHasTooManyPages() {
        expect("date=2026-11-30", page("c1", attempt(1, 2, "성공")));
        for (int i = 1; i < StarforceHistoryService.PAGES_PER_DAY; i++) {
            expect("cursor=c" + i, page("c" + (i + 1), attempt(1, 2, "성공")));
        }
        StarforceHistory history = service.history(KEY, DAY, DAY);
        nexon.verify();
        assertThat(history.attempts()).hasSize(StarforceHistoryService.PAGES_PER_DAY);
        assertThat(history.truncated()).isTrue();
    }

    @Test
    void stopsWhenTheCursorRepeats() {
        expect("date=2026-11-30", page("same", attempt(1, 2, "성공")));
        expect("cursor=same", page("same", attempt(3, 4, "성공")));
        StarforceHistory history = service.history(KEY, DAY, DAY);
        nexon.verify();
        assertThat(history.truncated()).isTrue();
        assertThat(history.attempts()).hasSize(2);
    }

    @Test
    void escapesTheCursor() {
        // +를 그대로 보내면 받는 쪽이 빈칸으로 읽는다
        expect("date=2026-11-30", page("ab+c/d==.e", attempt(1, 2, "성공")));
        expect("cursor=ab%2Bc%2Fd%3D%3D.e", page(null, attempt(2, 3, "성공")));
        assertThat(service.history(KEY, DAY, DAY).attempts()).hasSize(2);
        nexon.verify();
    }

    @Test
    void capsHowMuchOneAnswerHolds() {
        String[] thousand = java.util.Collections.nCopies(1000, attempt(1, 2, "성공")).toArray(String[]::new);
        for (int day = 0; day < 6; day++) {
            expect("date=" + DAY.minusDays(7).plusDays(day), page("d" + day + "p1", thousand));
            for (int i = 1; i < StarforceHistoryService.PAGES_PER_DAY; i++) {
                expect("cursor=d" + day + "p" + i, page("d" + day + "p" + (i + 1), thousand));
            }
        }
        StarforceHistory history = service.history(KEY, DAY.minusDays(7), DAY);
        assertThat(history.attempts()).hasSize(StarforceHistoryService.MAX_ATTEMPTS);
        assertThat(history.truncated()).isTrue();
    }

    @Test
    void explainsAWrongKeyWithoutRepeatingIt(CapturedOutput output) {
        expectError("date=2026-11-30", HttpStatus.BAD_REQUEST, "OPENAPI00005");
        assertThatThrownBy(() -> service.history(KEY, DAY, DAY)).isInstanceOfSatisfying(UserFacingException.class, e -> {
            assertThat(e.status()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(e.getMessage()).contains("키를 다시 확인").doesNotContain(KEY);
            assertThat(e.getCause()).isNull();
        });
        assertThat(output.getAll()).contains("OPENAPI00005").doesNotContain(KEY).doesNotContain("SECRET");
    }

    @Test
    void retriesOnceWhenNexonSaysTooMany() {
        expectError("date=2026-11-30", HttpStatus.TOO_MANY_REQUESTS, "OPENAPI00007");
        expect("date=2026-11-30", page(null, attempt(1, 2, "성공")));
        assertThat(service.history(KEY, DAY, DAY).attempts()).hasSize(1);
        nexon.verify();
        assertThat(pauses).containsExactly(StarforceHistoryService.RETRY_MILLIS);
    }

    @Test
    void givesUpWhenNexonKeepsSayingTooMany() {
        expectError("date=2026-11-30", HttpStatus.TOO_MANY_REQUESTS, "OPENAPI00007");
        expectError("date=2026-11-30", HttpStatus.TOO_MANY_REQUESTS, "OPENAPI00007");
        assertThatThrownBy(() -> service.history(KEY, DAY, DAY)).isInstanceOfSatisfying(UserFacingException.class,
                e -> assertThat(e.status()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS));
        nexon.verify();
    }

    @Test
    void explainsOtherRefusals(CapturedOutput output) {
        expectError("date=2026-11-30", HttpStatus.BAD_REQUEST, "OPENAPI00010");
        assertThatThrownBy(() -> service.history(KEY, DAY, DAY)).hasMessageContaining("점검");
        nexon.reset();
        expectError("date=2026-11-30", HttpStatus.BAD_REQUEST, "OPENAPI00009");
        assertThatThrownBy(() -> service.history(KEY, DAY, DAY)).hasMessageContaining("준비");
        nexon.reset();
        expectError("date=2026-11-30", HttpStatus.FORBIDDEN, "OPENAPI00002");
        assertThatThrownBy(() -> service.history(KEY, DAY, DAY)).hasMessageContaining("받을 수 없어요");
        nexon.reset();
        // 이름이 제 모양이 아니면 로그에 옮기지 않는다
        expectError("date=2026-11-30", HttpStatus.INTERNAL_SERVER_ERROR, "<script>" + KEY);
        assertThatThrownBy(() -> service.history(KEY, DAY, DAY)).isInstanceOfSatisfying(UserFacingException.class,
                e -> assertThat(e.status()).isEqualTo(HttpStatus.BAD_GATEWAY));
        assertThat(output.getAll()).doesNotContain(KEY).doesNotContain("<script>");
    }

    @Test
    void failsWhenTheAnswerHasAnotherShape(CapturedOutput output) {
        expect("date=2026-11-30", "{\"count\":0,\"starforce_history\":\"none\"}");
        assertThatThrownBy(() -> service.history(KEY, DAY, DAY)).isInstanceOfSatisfying(UserFacingException.class,
                e -> assertThat(e.status()).isEqualTo(HttpStatus.BAD_GATEWAY));
        nexon.reset();
        expect("date=2026-11-30", "not json");
        assertThatThrownBy(() -> service.history(KEY, DAY, DAY)).isInstanceOf(UserFacingException.class);
        nexon.reset();
        nexon.expect(ExpectedCount.once(), requestTo(PATH + "date=2026-11-30")).andRespond(request -> {
            throw new IOException("connect to nexon with " + KEY + " failed");
        });
        assertThatThrownBy(() -> service.history(KEY, DAY, DAY)).isInstanceOfSatisfying(UserFacingException.class, e -> {
            assertThat(e.getMessage()).doesNotContain(KEY);
            assertThat(e.getCause()).isNull();
        });
        assertThat(output.getAll()).doesNotContain(KEY);
    }

    @Test
    void doesNothingWhenTurnedOff() {
        StarforceHistoryService off = new StarforceHistoryService(RestClient.builder().build(), properties(false), Clock.systemUTC(), pauses::add);
        assertThatThrownBy(() -> off.history(KEY, DAY, DAY)).isInstanceOfSatisfying(UserFacingException.class,
                e -> assertThat(e.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
    }
}
