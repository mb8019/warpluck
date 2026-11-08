package io.github.mb8019.warpluck.bluearchive;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import io.github.mb8019.warpluck.codes.RedeemCodes;

class BlueArchiveCouponServiceTest {

    private static final String FORUM = "https://forum.test";
    private static final String EVENTS = FORUM + "/api/v1/board/1039/threads?alias=bluearchive&pageNo=1&paginationType=PAGING"
            + "&pageSize=15&blockSize=5&hideType=WEB";
    private static final String NOTICES = EVENTS.replace("/1039/", "/1018/");

    private MockRestServiceServer server;
    private BlueArchiveCouponService service;
    private final MollulogFutureServiceTest.MutableClock clock = new MollulogFutureServiceTest.MutableClock(
            Instant.parse("2026-10-26T09:00:00Z"));

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        // 공지 본문은 동시에 받아서 순서가 정해져 있지 않다
        server = MockRestServiceServer.bindTo(builder).ignoreExpectOrder(true).build();
        service = new BlueArchiveCouponService(builder.build(), MollulogFutureServiceTest.PROPERTIES, clock);
    }

    private static String list(String... threads) {
        return "{\"threads\":[" + String.join(",", threads) + "],\"totalElements\":\"" + threads.length + "\"}";
    }

    /** 게시판 목록의 한 줄 (createDate는 epoch 초) */
    private static String listed(String id, String postedAt) {
        return "{\"threadId\":\"%s\",\"title\":\"공지\",\"createDate\":%d,\"isDelete\":false}"
                .formatted(id, Instant.parse(postedAt).getEpochSecond());
    }

    private static String thread(String title, String html) {
        return "{\"threadId\":\"1\",\"title\":\"" + title + "\",\"content\":\"" + html.replace("\"", "\\\"") + "\"}";
    }

    private static String couponTable(String code, String reward, String until) {
        return "<table><tr><td><p>쿠폰 번호</p></td><td><p>보상</p></td></tr><tr><td><p>" + code + "</p></td><td><p>" + reward
                + "</p></td></tr></table><p>쿠폰 번호는 " + until + "까지 계정당 1회 입력 및 사용할 수 있습니다.</p>";
    }

    private void expectThread(String id, String body) {
        server.expect(requestTo(FORUM + "/api/v1/thread/" + id + "?alias=bluearchive"))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }

    @Test
    void collectsCouponsFromRecentNoticesNewestFirst() {
        server.expect(requestTo(EVENTS)).andRespond(withSuccess(list(
                listed("300", "2026-10-23T00:00:00Z"),
                listed("200", "2026-10-17T03:00:00Z"),
                // lookback(60일)보다 오래된 공지는 읽지 않는다
                listed("100", "2026-07-01T00:00:00Z")), MediaType.APPLICATION_JSON));
        server.expect(requestTo(NOTICES)).andRespond(withSuccess(list(listed("400", "2026-10-25T00:00:00Z")), MediaType.APPLICATION_JSON));
        expectThread("300", thread("특별 선물!", couponTable("NEWCOUPON1", "청휘석 600개", "11월 9일(월) 오후 11시 59분")));
        expectThread("200", thread("온타임 보상", "<p>접속하면 우편으로 청휘석 600개를 드립니다.</p>"));
        // 같은 쿠폰의 유효 기간 안내: 하나로 합치고, 주소는 처음 알린 공지를 쓴다
        expectThread("400", thread("유효 기간 안내", couponTable("NEWCOUPON1", "청휘석 600개", "11월 9일(월) 오후 11시 59분")));

        RedeemCodes result = service.codes();

        server.verify();
        assertThat(result.game()).isEqualTo("bluearchive");
        assertThat(result.checkedAt()).isEqualTo(clock.now);
        assertThat(result.stale()).isFalse();
        assertThat(result.codes()).containsExactly(new RedeemCodes.Code("NEWCOUPON1", List.of("청휘석 600개"),
                "https://mcoupon.nexon.com/bluearchive", Instant.parse("2026-11-09T15:00:00Z"),
                FORUM + "/bluearchive/board_view?board=1039&thread=300"));
    }

    @Test
    void readsOnlyNewNoticesOnRefreshAndDropsExpiredCoupons() {
        server.expect(requestTo(EVENTS)).andRespond(withSuccess(list(listed("300", "2026-10-23T00:00:00Z")), MediaType.APPLICATION_JSON));
        server.expect(requestTo(NOTICES)).andRespond(withSuccess(list(), MediaType.APPLICATION_JSON));
        expectThread("300", thread("선물", couponTable("FIRSTCOUPON", "청휘석 300개", "10월 30일(금) 오후 11시 59분")));
        service.codes();
        server.verify();
        server.reset();

        // 30분 뒤: 목록은 다시 받지만 이미 읽은 공지(300)는 다시 받지 않는다
        clock.now = clock.now.plus(Duration.ofMinutes(31));
        server.expect(requestTo(EVENTS)).andRespond(withSuccess(list(
                listed("500", "2026-10-26T09:10:00Z"), listed("300", "2026-10-23T00:00:00Z")), MediaType.APPLICATION_JSON));
        server.expect(requestTo(NOTICES)).andRespond(withSuccess(list(), MediaType.APPLICATION_JSON));
        expectThread("500", thread("새 선물", couponTable("SECONDCOUPON", "청휘석 600개", "11월 9일(월) 오후 11시 59분")));
        assertThat(service.codes().codes()).extracting(RedeemCodes.Code::code).containsExactly("SECONDCOUPON", "FIRSTCOUPON");
        server.verify();

        // 기한이 지나면 다시 받기 전이라도 뺀다
        clock.now = Instant.parse("2026-10-30T15:00:00Z");
        server.reset();
        server.expect(requestTo(EVENTS)).andRespond(withServerError());
        server.expect(requestTo(NOTICES)).andRespond(withServerError());
        RedeemCodes later = service.codes();
        assertThat(later.codes()).extracting(RedeemCodes.Code::code).containsExactly("SECONDCOUPON");
        assertThat(later.stale()).isTrue();
    }

    @Test
    void keepsUndatedCouponsOnlyForAWhileAfterTheNotice() {
        server.expect(requestTo(EVENTS)).andRespond(withSuccess(list(listed("300", "2026-09-20T00:00:00Z")), MediaType.APPLICATION_JSON));
        server.expect(requestTo(NOTICES)).andRespond(withSuccess(list(listed("301", "2026-10-20T00:00:00Z")), MediaType.APPLICATION_JSON));
        expectThread("300", thread("선물", "<p>쿠폰 번호: OLDUNDATED1</p>"));
        expectThread("301", thread("선물", "<p>쿠폰 번호: NEWUNDATED1</p>"));

        // 기한을 못 찾은 쿠폰은 공지 뒤 30일까지만
        assertThat(service.codes().codes()).extracting(RedeemCodes.Code::code).containsExactly("NEWUNDATED1");
    }

    @Test
    void retriesANoticeThatFailedAndShowsWhatItHas() {
        server.expect(requestTo(EVENTS)).andRespond(withSuccess(list(
                listed("300", "2026-10-23T00:00:00Z"), listed("301", "2026-10-24T00:00:00Z")), MediaType.APPLICATION_JSON));
        server.expect(requestTo(NOTICES)).andRespond(withSuccess(list(), MediaType.APPLICATION_JSON));
        expectThread("300", thread("선물", couponTable("GOODCOUPON1", "청휘석 300개", "11월 9일(월) 오후 11시 59분")));
        server.expect(requestTo(FORUM + "/api/v1/thread/301?alias=bluearchive")).andRespond(withServerError());

        RedeemCodes first = service.codes();
        assertThat(first.codes()).extracting(RedeemCodes.Code::code).containsExactly("GOODCOUPON1");
        assertThat(first.stale()).isTrue();
        server.verify();
        server.reset();

        // retryAfter(5분) 뒤에 못 읽은 공지만 다시 받는다
        clock.now = clock.now.plus(Duration.ofMinutes(6));
        server.expect(requestTo(EVENTS)).andRespond(withSuccess(list(
                listed("300", "2026-10-23T00:00:00Z"), listed("301", "2026-10-24T00:00:00Z")), MediaType.APPLICATION_JSON));
        server.expect(requestTo(NOTICES)).andRespond(withSuccess(list(), MediaType.APPLICATION_JSON));
        expectThread("301", thread("선물", couponTable("LATECOUPON1", "청휘석 300개", "11월 9일(월) 오후 11시 59분")));
        RedeemCodes second = service.codes();
        server.verify();
        assertThat(second.codes()).extracting(RedeemCodes.Code::code).containsExactly("LATECOUPON1", "GOODCOUPON1");
        assertThat(second.stale()).isFalse();
    }

    @Test
    void warmsUpInTheBackgroundOnStart() {
        java.util.Queue<Runnable> queued = new java.util.ArrayDeque<>();
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        service = new BlueArchiveCouponService(builder.build(), MollulogFutureServiceTest.PROPERTIES, clock, queued::add);
        server.expect(requestTo(EVENTS)).andRespond(withSuccess(list(), MediaType.APPLICATION_JSON));
        server.expect(requestTo(NOTICES)).andRespond(withSuccess(list(), MediaType.APPLICATION_JSON));
        service.warmUp();
        assertThat(queued).hasSize(1);
        queued.poll().run();
        server.verify();
        assertThat(service.codesForPage().checkedAt()).isEqualTo(clock.now);
    }

    @Test
    void servesTheSavedCouponsToThePageAndChecksAgainInTheBackground() {
        java.util.Queue<Runnable> queued = new java.util.ArrayDeque<>();
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        service = new BlueArchiveCouponService(builder.build(), MollulogFutureServiceTest.PROPERTIES, clock, queued::add);
        server.expect(requestTo(EVENTS)).andRespond(withServerError());
        server.expect(requestTo(NOTICES)).andRespond(withServerError());
        // 처음에는 확인이 끝날 때까지 기다린다 (실패해도 그 결과를 준다)
        assertThat(service.codesForPage().checkedAt()).isNull();
        assertThat(queued).isEmpty();
        server.verify();

        // 다시 해 볼 때가 되면 바로 답하고 뒤에서 확인한다
        clock.now = clock.now.plus(Duration.ofMinutes(6));
        server.reset();
        server.expect(requestTo(EVENTS)).andRespond(withSuccess(list(), MediaType.APPLICATION_JSON));
        server.expect(requestTo(NOTICES)).andRespond(withSuccess(list(), MediaType.APPLICATION_JSON));
        assertThat(service.codesForPage().checkedAt()).isNull();
        assertThat(queued).hasSize(1);
        queued.poll().run();
        server.verify();
        assertThat(service.codesForPage().checkedAt()).isEqualTo(clock.now);
    }

    @Test
    void reportsNothingWhenTheForumIsDown() {
        server.expect(requestTo(EVENTS)).andRespond(withServerError());
        server.expect(requestTo(NOTICES)).andRespond(withServerError());

        RedeemCodes result = service.codes();

        assertThat(result.checkedAt()).isNull();
        assertThat(result.codes()).isEmpty();
        // 실패한 뒤 retryAfter 동안은 다시 묻지 않는다 (기대한 요청 외에는 오류가 난다)
        clock.now = clock.now.plus(Duration.ofMinutes(1));
        assertThat(service.codes().checkedAt()).isNull();
        server.verify();
    }

    @Test
    void alertsReadTheBoardsAgainWhenTheListIsOlderThanTheyAllow() {
        // 화면이 18:59에 읽어 둔 목록
        server.expect(requestTo(EVENTS)).andRespond(withSuccess(list(), MediaType.APPLICATION_JSON));
        server.expect(requestTo(NOTICES)).andRespond(withSuccess(list(), MediaType.APPLICATION_JSON));
        service.codes();
        server.verify();
        server.reset();

        // 6분 뒤 디스코드 알림: 30분이 안 됐어도 1분보다 오래됐으면 다시 읽어서 정각에 올라온 공지를 찾는다
        clock.now = clock.now.plus(Duration.ofMinutes(6));
        server.expect(requestTo(EVENTS)).andRespond(withSuccess(list(listed("700", "2026-10-24T09:00:00Z")), MediaType.APPLICATION_JSON));
        server.expect(requestTo(NOTICES)).andRespond(withSuccess(list(), MediaType.APPLICATION_JSON));
        expectThread("700", thread("5주년 기념 애니버서리 쿠폰 안내", couponTable("5YEARSWITHSENSEI", "청휘석 600개", "11월 24일(화) 오후 11시 59분")));
        assertThat(service.codes(Duration.ofMinutes(1)).codes()).extracting(RedeemCodes.Code::code).containsExactly("5YEARSWITHSENSEI");
        server.verify();
        server.reset();

        // 화면은 그대로 refresh 간격을 지킨다 (요청 기대가 없으니 다시 물으면 실패)
        clock.now = clock.now.plus(Duration.ofMinutes(5));
        assertThat(service.codes().codes()).extracting(RedeemCodes.Code::code).containsExactly("5YEARSWITHSENSEI");
        server.verify();
    }
}
