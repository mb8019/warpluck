package io.github.mb8019.warpluck.eternalreturn;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import io.github.mb8019.warpluck.codes.RedeemCodeProperties;
import io.github.mb8019.warpluck.codes.RedeemCodes;

class EternalReturnCouponServiceTest {

    private static final String EVENTS = "https://steam.test/events/ajaxgetpartnereventspageable/";
    private static final String REQUEST = EVENTS + "?clan_accountid=0&appid=1049590&offset=0&count=50&l=koreana";

    private MockRestServiceServer server;
    private RestClient client;
    /** 한국 시간 2026년 11월 5일 낮: 개발팀과의 만남 쿠폰 두 개(11/10 23:59까지)만 쓸 수 있다 */
    private Instant now = Instant.parse("2026-11-05T03:00:00Z");

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = builder.build();
    }

    private EternalReturnCouponService service(boolean enabled) {
        return service(enabled, List.of());
    }

    private EternalReturnCouponService service(boolean enabled, List<RedeemCodeProperties.ExtraCode> extra) {
        Clock clock = new Clock() {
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
        };
        return new EternalReturnCouponService(client, new EternalReturnProperties(enabled, EVENTS, 1049590, 50, Duration.ofMinutes(10),
                Duration.ofMinutes(5), Duration.ofDays(7), extra), clock, Runnable::run);
    }

    private void expectEvents() {
        server.expect(requestTo(REQUEST)).andRespond(withSuccess(EternalReturnCouponsTest.fixture(), MediaType.APPLICATION_JSON));
    }

    @Test
    void showsOnlyCouponsThatCanStillBeUsedNewestFirst() {
        EternalReturnCouponService service = service(true);
        expectEvents();
        RedeemCodes codes = service.codesForPage();
        server.verify();
        assertThat(codes.game()).isEqualTo("eternalreturn");
        assertThat(codes.checkedAt()).isEqualTo(now);
        assertThat(codes.stale()).isFalse();
        assertThat(codes.codes()).extracting(RedeemCodes.Code::code).containsExactly("SEASON13GLORY", "DEVGIFT2U");
        RedeemCodes.Code glory = codes.codes().getFirst();
        // 게임 안에서 입력한다: 교환 주소 대신 공지 주소
        assertThat(glory.redeemUrl()).isNull();
        assertThat(glory.noticeUrl()).isEqualTo("https://store.steampowered.com/news/app/1049590/view/680765564125187187?l=koreana");

        // 기한(11/10 23:59)이 지나면 다시 받기 전이라도 뺀다
        now = Instant.parse("2026-11-10T15:00:00Z");
        assertThat(service.codes(Duration.ofDays(30)).codes()).isEmpty();
    }

    @Test
    void mergesTheSameCouponAndKeepsUndatedOnesForAWeek() {
        // 9월 5일: 시즌 스타트 쿠폰이 8/13 공개 공지와 9/3 임박 공지 둘 다에 있다 → 하나로, 주소는 처음 알린 공지(8/13)
        // (그 뒤에 올라온 공지는 아직 없는 것으로 본다)
        now = Instant.parse("2026-09-05T00:00:00Z");
        EternalReturnCouponService service = service(true);
        expectEvents();
        RedeemCodes september = service.codes();
        server.verify();
        assertThat(september.codes()).extracting(RedeemCodes.Code::code).containsExactly("GOS12SAILING");
        assertThat(september.codes().getFirst().noticeUrl()).endsWith("/view/671751488532381705?l=koreana");
        assertThat(september.codes().getFirst().rewards()).hasSize(6);

        // 9월 23일: 보름달 쿠폰은 기한이 이미지에만 있다(9/22 공지)
        now = Instant.parse("2026-09-23T00:00:00Z");
        server.reset();
        expectEvents();
        RedeemCodes codes = service.codes();
        server.verify();
        assertThat(codes.codes()).extracting(RedeemCodes.Code::code).containsExactly("ERGIFTBOX");
        assertThat(codes.codes().getFirst().expiresAt()).isNull();

        // 공지 뒤 7일이 지나면 기한을 모르는 쿠폰도 뺀다
        now = Instant.parse("2026-09-29T10:00:00Z");
        server.reset();
        expectEvents();
        assertThat(service.codes().codes()).isEmpty();
    }

    @Test
    void keepsWhatItHadWhenSteamFailsAndWaitsBeforeTryingAgain() {
        EternalReturnCouponService service = service(true);
        expectEvents();
        service.codes();
        server.verify();
        server.reset();
        Instant first = now;

        now = now.plus(Duration.ofMinutes(11));
        server.expect(requestTo(REQUEST)).andRespond(withServerError());
        RedeemCodes failed = service.codes();
        server.verify();
        server.reset();
        assertThat(failed.stale()).isTrue();
        assertThat(failed.checkedAt()).isEqualTo(first);
        assertThat(failed.codes()).hasSize(2);

        // 5분 안에는 다시 묻지 않는다 (요청 기대가 없으니 물으면 실패)
        now = now.plus(Duration.ofMinutes(3));
        service.codes();
        server.verify();

        now = now.plus(Duration.ofMinutes(3));
        server.expect(requestTo(REQUEST)).andRespond(withSuccess("{\"success\":2}", MediaType.APPLICATION_JSON));
        assertThat(service.codes().stale()).isTrue();
        server.verify();
    }

    @Test
    void addsCouponsPutInByHandThatSteamDoesNotHave() {
        // 시즌 13 카운트다운 쿠폰(GLORYBLAIR 등)은 공식 X에만 올라오고 스팀 공지에는 없었다 (2026-11-15)
        EternalReturnCouponService service = service(true, List.of(
                new RedeemCodeProperties.ExtraCode(" gloryblair ", List.of("2,000 A-Coin", " ", "럭키★ 박스 1개"), "2026-11-18T23:59:59+09:00"),
                // 스팀 공지에도 있는 쿠폰은 공지 것(주소·기한)을 쓴다
                new RedeemCodeProperties.ExtraCode("SEASON13GLORY", List.of(), "2026-12-31T23:59:59+09:00"),
                // 지난 것, 기한이 없거나 읽을 수 없는 것, 코드 모양이 아닌 것은 쓰지 않는다
                new RedeemCodeProperties.ExtraCode("OLDCOUPON", List.of(), "2026-11-01T23:59:59+09:00"),
                new RedeemCodeProperties.ExtraCode("NODATE", List.of(), null),
                new RedeemCodeProperties.ExtraCode("BADDATE", List.of(), "11/18"),
                new RedeemCodeProperties.ExtraCode("NOT A CODE", List.of(), "2026-11-18T23:59:59+09:00")));
        expectEvents();
        RedeemCodes codes = service.codesForPage();
        server.verify();
        assertThat(codes.codes()).extracting(RedeemCodes.Code::code).containsExactly("GLORYBLAIR", "SEASON13GLORY", "DEVGIFT2U");
        RedeemCodes.Code blair = codes.codes().getFirst();
        assertThat(blair.rewards()).containsExactly("2,000 A-Coin", "럭키★ 박스 1개");
        assertThat(blair.expiresAt()).isEqualTo(Instant.parse("2026-11-18T14:59:59Z"));
        assertThat(blair.noticeUrl()).isNull();
        assertThat(codes.codes().get(1).noticeUrl()).isNotNull();
        assertThat(codes.codes().get(1).expiresAt()).isBefore(Instant.parse("2026-11-12T00:00:00Z"));

        // 기한이 지나면 빠진다 (그사이 10분이 지나서 목록도 다시 받는다)
        server.reset();
        expectEvents();
        now = Instant.parse("2026-11-18T15:00:00Z");
        assertThat(service.codesForPage().codes()).extracting(RedeemCodes.Code::code).doesNotContain("GLORYBLAIR");
    }

    @Test
    void nothingWhenOff() {
        EternalReturnCouponService service = service(false);
        RedeemCodes codes = service.codesForPage();
        server.verify();
        assertThat(codes.codes()).isEmpty();
        assertThat(codes.checkedAt()).isNull();
    }
}
