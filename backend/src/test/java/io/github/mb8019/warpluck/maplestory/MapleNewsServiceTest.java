package io.github.mb8019.warpluck.maplestory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

@ExtendWith(OutputCaptureExtension.class)
class MapleNewsServiceTest {

    private static final String API = "https://nexon.test";
    private static final String KEY = "test_0123456789abcdef";
    /** 한국 시간 2026년 11월 28일(토) 오후 3시: 금요일에 올라온 썬데이 공지가 진행 중 목록에 있는 때 */
    private static final Instant NOW = Instant.parse("2026-11-28T06:00:00Z");

    private MockRestServiceServer nexon;
    private RestClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        nexon = MockRestServiceServer.bindTo(builder).ignoreExpectOrder(true).build();
        client = builder.build();
    }

    private static MapleProperties properties(String key, int dailyCalls) {
        return new MapleProperties(true, API, key, dailyCalls, Duration.ofMinutes(30), Duration.ofMinutes(5), Duration.ofSeconds(1));
    }

    /** 테스트가 돌리는 시계 */
    private final AtomicReference<Instant> time = new AtomicReference<>(NOW);

    private MapleNewsService service(Instant now, MapleProperties properties) {
        time.set(now);
        return new MapleNewsService(client, properties, new Clock() {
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
                return time.get();
            }
        });
    }

    private void pass(Duration duration) {
        time.set(time.get().plus(duration));
    }

    private void expectFailure(String path) {
        nexon.expect(ExpectedCount.once(), requestTo(API + path)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS)
                .contentType(MediaType.APPLICATION_JSON).body("{\"error\":{\"name\":\"OPENAPI00007\",\"message\":\"Too Many Requests\"}}"));
    }

    private static String item(long id, String title, String date) {
        return "{\"title\":\"%s\",\"url\":\"https://maplestory.nexon.com/News/Notice/All/%d\",\"notice_id\":%d,\"date\":\"%s\"}".formatted(title, id, id, date);
    }

    private static String event(long id, String title, String date, String start, String end) {
        return ("{\"title\":\"%s\",\"url\":\"https://maplestory.nexon.com/News/Event/%d\",\"notice_id\":%d,\"date\":\"%s\","
                + "\"date_event_start\":\"%s\",\"date_event_end\":\"%s\"}").formatted(title, id, id, date, start, end);
    }

    private void expect(String path, String body) {
        nexon.expect(ExpectedCount.once(), requestTo(API + path)).andExpect(header(MapleNewsService.KEY_HEADER, KEY))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }

    private static final String NOTICES = "{\"notice\":[" + String.join(",",
            item(150550, "12/3(목) 넥슨 정기점검 안내", "2026-12-01T00:00+09:00"),
            item(150506, "[패치완료] 11/24(화) ver1.2.421 마이너버전(4) 패치 (16:05 적용)", "2026-11-24T00:00+09:00"),
            item(150494, "[점검완료] 11/19(목) 전체 월드 채널 점검 (17:00~17:50)", "2026-11-19T00:00+09:00"),
            item(150474, "[점검완료] 11/19(목) ver1.2.421 클라이언트 패치(4:00~10:00)", "2026-11-17T00:00+09:00"),
            item(150460, "[넥슨 X 네이버] 네이버 로그인 회원 결제 이벤트 안내", "2026-11-16T00:00+09:00")) + "]}";
    private static final String UPDATES = "{\"update_notice\":[" + String.join(",",
            item(816, "클라이언트 1.2.421 업데이트 안내", "2026-11-18T00:00+09:00"),
            item(815, "클라이언트 1.2.420 업데이트 안내", "2026-10-21T00:00+09:00")) + "]}";
    private static final String EVENTS = "{\"event_notice\":[" + String.join(",",
            event(1421, "썬데이 메이플", "2026-11-27T10:00+09:00", "2026-11-29T00:00+09:00", "2026-11-29T23:59+09:00"),
            event(1416, "메이플스토리X 블루 아카이브", "2026-11-19T10:00+09:00", "2026-11-19T10:00+09:00", "2026-12-16T23:59+09:00"),
            event(1410, "프리미엄PC방 접속보상 이벤트", "2026-11-20T10:00+09:00", "2026-11-20T00:00+09:00", "2026-12-17T23:59+09:00"),
            event(1408, "직업 추천 AWARDS", "2026-11-12T10:00+09:00", "2026-11-12T10:00+09:00", "2026-12-09T23:59+09:00"),
            event(1399, "지난 이벤트", "2026-10-16T10:00+09:00", "2026-10-18T00:00+09:00", "2026-10-18T23:59+09:00")) + "]}";
    private static final String DETAIL = "{\"title\":\"썬데이 메이플\",\"url\":\"https://maplestory.nexon.com/News/Event/1421\",\"contents\":"
            + "\"<img src='x.png' alt=''><p class=\\\"b_srch\\\" style=\\\"top:1%\\\">썬데이 메이플</p><p class=\\\"b_srch\\\" style=\\\"top:2%\\\">주문의 흔적 강화 비용 50% 할인</p>"
            + "<a title=\\\"게임정보 '스타포스 강화' 바로가기\\\"></a>\"}";

    private void expectAll() {
        expect("/maplestory/v1/notice", NOTICES);
        expect("/maplestory/v1/notice-update", UPDATES);
        expect("/maplestory/v1/notice-event", EVENTS);
        expect("/maplestory/v1/notice-event/detail?notice_id=1421", DETAIL);
    }

    @Test
    void showsSundayMapleEventsMaintenanceAndUpdates() {
        expectAll();
        MapleNewsService service = service(NOW, properties(KEY, 600));
        service.tick();
        nexon.verify();
        MapleNews news = service.news();
        assertThat(news.available()).isTrue();
        assertThat(news.stale()).isFalse();
        assertThat(news.checkedAt()).isEqualTo(NOW);
        assertThat(news.sunday()).isNotNull();
        assertThat(news.sunday().date()).isEqualTo(LocalDate.of(2026, 11, 29));
        assertThat(news.sunday().special()).isFalse();
        assertThat(news.sunday().benefits()).containsExactly("주문의 흔적 강화 비용 50% 할인");
        assertThat(news.sunday().benefitsRead()).isTrue();
        assertThat(news.sunday().topic()).isEqualTo("스타포스 강화");
        assertThat(news.sunday().url()).isEqualTo("https://maplestory.nexon.com/News/Event/1421");
        // 이벤트: 썬데이와 이미 끝난 것은 빼고, 먼저 끝나는 것부터
        assertThat(news.events()).extracting(MapleNews.Event::id).containsExactly(1408L, 1416L, 1410L);
        // 점검: 결제 점검(넥슨 정기점검)과 그 밖의 공지는 빼고 최신 먼저
        assertThat(news.maintenance()).extracting(MapleNews.Notice::id).containsExactly(150506L, 150494L, 150474L);
        assertThat(news.maintenance()).extracting(MapleNews.Notice::kind).containsExactly("patch", "maintenance", "maintenance");
        assertThat(news.maintenance()).allMatch(MapleNews.Notice::done);
        assertThat(news.updates()).extracting(MapleNews.Notice::id).containsExactly(816L, 815L);
        assertThat(service.callsToday()).isEqualTo(4);
    }

    @Test
    void withoutAKeyItAsksNothingAndSaysItIsNotReady() {
        for (String key : new String[] {"", "  ", "짧음", "has space in it", null}) {
            MapleNewsService service = service(NOW, properties(key, 600));
            service.tick();
            MapleNews news = service.news();
            assertThat(news.available()).isFalse();
            assertThat(news.events()).isEmpty();
            assertThat(service.callsToday()).isZero();
        }
        // 한 번도 요청하지 않았다
        nexon.verify();
    }

    @Test
    void doesNotAskAgainBeforeTheRefreshTime() {
        expectAll();
        MapleNewsService service = service(NOW, properties(KEY, 600));
        service.tick();
        service.tick();
        service.tick();
        nexon.verify();
        assertThat(service.callsToday()).isEqualTo(4);
    }

    @Test
    void keepsWhatItHadAndAsksAgainOnlyForTheListThatFailed() {
        expect("/maplestory/v1/notice", NOTICES);
        expect("/maplestory/v1/notice-update", UPDATES);
        expectFailure("/maplestory/v1/notice-event");
        MapleNewsService service = service(NOW, properties(KEY, 600));
        service.tick();
        nexon.verify();
        MapleNews news = service.news();
        assertThat(news.available()).isTrue();
        assertThat(news.stale()).isTrue();
        assertThat(news.events()).isEmpty();
        assertThat(news.sunday()).isNull();
        assertThat(news.maintenance()).hasSize(3);
        // 5분이 지나기 전에는 다시 묻지 않는다
        nexon.reset();
        pass(Duration.ofMinutes(4));
        service.tick();
        nexon.verify();
        // 5분 뒤: 못 받은 목록(이벤트)과 썬데이 본문만 묻는다. 다른 두 목록은 다시 묻지 않는다
        pass(Duration.ofMinutes(1));
        expect("/maplestory/v1/notice-event", EVENTS);
        expect("/maplestory/v1/notice-event/detail?notice_id=1421", DETAIL);
        service.tick();
        nexon.verify();
        assertThat(service.news().stale()).isFalse();
        assertThat(service.news().sunday()).isNotNull();
        assertThat(service.callsToday()).isEqualTo(5);
    }

    @Test
    void waitsLongerEachTimeItFailsAgainSoTheDayIsNotUsedUp() {
        MapleNewsService service = service(NOW, properties(KEY, 600));
        // 다시 해 보는 간격: 5분, 10분, 20분, 그 뒤로는 30분(refresh)
        assertThat(service.retryDelay(1)).isEqualTo(Duration.ofMinutes(5));
        assertThat(service.retryDelay(2)).isEqualTo(Duration.ofMinutes(10));
        assertThat(service.retryDelay(3)).isEqualTo(Duration.ofMinutes(20));
        assertThat(service.retryDelay(4)).isEqualTo(Duration.ofMinutes(30));
        assertThat(service.retryDelay(40)).isEqualTo(Duration.ofMinutes(30));
        // 넥슨이 하루 종일 안 될 때: 5분마다 확인해도 하루에 보내는 요청은 한도(600)에 한참 못 미친다 (한국 시간 0시부터 하루)
        time.set(Instant.parse("2026-11-27T15:00:00Z"));
        for (int minute = 0; minute < 24 * 60; minute += 5) {
            nexon.reset();
            for (String path : new String[] {"/maplestory/v1/notice", "/maplestory/v1/notice-update", "/maplestory/v1/notice-event"}) {
                nexon.expect(ExpectedCount.manyTimes(), requestTo(API + path)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
            }
            service.tick();
            pass(Duration.ofMinutes(5));
        }
        // 30분마다 셋(전체) + 그 사이 5·10·20분 뒤의 다시 해 보기: 하루 300번을 넘지 않는다
        assertThat(service.callsToday()).isBetween(100, 300);
        assertThat(service.news().stale()).isTrue();
        assertThat(service.news().checkedAt()).isNull();
    }

    @Test
    void asksForEverythingAgainAfterTheRefreshTimeAndCountsCallsPerKoreanDay() {
        // 한국 시간 11월 28일 오후 11시 50분에 시작: 4번
        expectAll();
        MapleNewsService service = service(Instant.parse("2026-11-28T14:50:00Z"), properties(KEY, 4));
        service.tick();
        nexon.verify();
        assertThat(service.callsToday()).isEqualTo(4);
        // 29분 뒤(자정 지나 0시 19분): 아직 다시 받을 때가 아니다
        nexon.reset();
        pass(Duration.ofMinutes(29));
        service.tick();
        nexon.verify();
        // 30분 뒤: 날이 바뀌어 한도가 새로 시작됐다. 목록 셋만 다시 받고, 썬데이 본문은 읽은 지 6시간이 안 돼서 다시 읽지 않는다
        pass(Duration.ofMinutes(1));
        expect("/maplestory/v1/notice", NOTICES);
        expect("/maplestory/v1/notice-update", UPDATES);
        expect("/maplestory/v1/notice-event", EVENTS);
        service.tick();
        nexon.verify();
        assertThat(service.callsToday()).isEqualTo(3);
        assertThat(service.news().sunday().benefits()).hasSize(1);
        // 6시간 뒤에는 본문도 다시 읽는다 (한도 4번 가운데 남은 한 번으로는 목록 하나만 받는다: 한도를 넘기지 않는다)
        nexon.reset();
        pass(Duration.ofHours(6));
        expect("/maplestory/v1/notice", NOTICES);
        service.tick();
        nexon.verify();
        assertThat(service.callsToday()).isEqualTo(4);
    }

    @Test
    void aDetailThatCannotBeReadIsNotReportedAsImageOnly() {
        expect("/maplestory/v1/notice", NOTICES);
        expect("/maplestory/v1/notice-update", UPDATES);
        expect("/maplestory/v1/notice-event", EVENTS);
        // 본문 요청이 오류 모양으로 답한다 (200이지만 contents가 없다)
        expect("/maplestory/v1/notice-event/detail?notice_id=1421", "{\"error\":{\"name\":\"OPENAPI00009\",\"message\":\"Data Preparing\"}}");
        MapleNewsService service = service(NOW, properties(KEY, 600));
        service.tick();
        MapleNews news = service.news();
        assertThat(news.stale()).isFalse();
        assertThat(news.sunday()).isNotNull();
        assertThat(news.sunday().benefits()).isEmpty();
        assertThat(news.sunday().benefitsRead()).isFalse();
        // 다음 전체 확인 때 다시 읽는다
        nexon.reset();
        pass(Duration.ofMinutes(30));
        expectAll();
        service.tick();
        nexon.verify();
        assertThat(service.news().sunday().benefitsRead()).isTrue();
    }

    @Test
    void aListWhoseItemsCannotBeReadCountsAsNotReceived() {
        // 날짜 모양이 달라져 줄을 하나도 읽지 못하면 "이벤트가 없어요"가 아니라 못 받은 것으로 둔다
        expect("/maplestory/v1/notice", NOTICES);
        expect("/maplestory/v1/notice-update", UPDATES);
        expect("/maplestory/v1/notice-event", "{\"event_notice\":[{\"title\":\"썬데이 메이플\",\"notice_id\":1421,\"date\":\"11/27\"}]}");
        MapleNewsService service = service(NOW, properties(KEY, 600));
        service.tick();
        assertThat(service.news().stale()).isTrue();
        assertThat(service.news().events()).isEmpty();
    }

    @Test
    void theKeyIsNeverWrittenToTheLog(CapturedOutput output) {
        expect("/maplestory/v1/notice", NOTICES);
        nexon.expect(ExpectedCount.once(), requestTo(API + "/maplestory/v1/notice-update")).andRespond(withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON).body("{\"error\":{\"name\":\"OPENAPI00005\",\"message\":\"Invalid API Key " + KEY + "\"}}"));
        nexon.expect(ExpectedCount.once(), requestTo(API + "/maplestory/v1/notice-event")).andRespond(request -> {
            throw new java.io.IOException("connection reset while sending " + KEY);
        });
        MapleNewsService service = service(NOW, properties(KEY, 1000));
        service.scheduled();
        // 한도에 닿았을 때의 줄도 본다
        MapleNewsService capped = service(NOW, properties(KEY, 0));
        capped.scheduled();
        assertThat(output.getAll()).contains("maplestory news").doesNotContain(KEY);
    }

    @Test
    void anErrorBodyOrBrokenJsonIsTreatedAsNotReceived() {
        expect("/maplestory/v1/notice", "{\"error\":{\"name\":\"OPENAPI00010\",\"message\":\"Game Server Maintenance\"}}");
        expect("/maplestory/v1/notice-update", "<html>점검 중</html>");
        expect("/maplestory/v1/notice-event", "{\"event_notice\":[]}");
        MapleNewsService service = service(NOW, properties(KEY, 600));
        service.tick();
        MapleNews news = service.news();
        assertThat(news.stale()).isTrue();
        assertThat(news.checkedAt()).isEqualTo(NOW);
        assertThat(news.maintenance()).isEmpty();
        assertThat(news.updates()).isEmpty();
        assertThat(news.events()).isEmpty();
    }

    @Test
    void stopsAtTheDailyLimit() {
        // 하루 2번까지: 세 번째 목록(이벤트)은 묻지 않는다. 한참 뒤에 다시 확인해도 그날은 더 묻지 않는다
        expect("/maplestory/v1/notice", NOTICES);
        expect("/maplestory/v1/notice-update", UPDATES);
        MapleNewsService service = service(NOW, properties(KEY, 2));
        service.tick();
        pass(Duration.ofMinutes(5));
        service.tick();
        pass(Duration.ofMinutes(40));
        service.tick();
        nexon.verify();
        assertThat(service.callsToday()).isEqualTo(2);
        assertThat(service.news().stale()).isTrue();
        assertThat(service.news().maintenance()).hasSize(3);
    }

    @Test
    void theKeyNeverShowsInTheTextOfTheSettings() {
        assertThat(properties(KEY, 600).toString()).doesNotContain(KEY).contains("(가림)");
        assertThat(properties("", 600).toString()).contains("(없음)");
    }

    @Test
    void aSundayNoticeThatIsOverIsNotShown() {
        // 월요일: 어제의 썬데이 공지가 목록에 남아 있어도 보여 주지 않고, 본문도 읽지 않는다
        expect("/maplestory/v1/notice", NOTICES);
        expect("/maplestory/v1/notice-update", UPDATES);
        expect("/maplestory/v1/notice-event", EVENTS);
        MapleNewsService service = service(Instant.parse("2026-11-30T00:00:00Z"), properties(KEY, 600));
        service.tick();
        nexon.verify();
        assertThat(service.news().sunday()).isNull();
        assertThat(service.callsToday()).isEqualTo(3);
    }
}
