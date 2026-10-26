package io.github.mb8019.warpluck.bluearchive;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

class NexonCouponParserTest {

    /** 공지를 올린 시각 (2026-10-23 오전 9시, 한국 시간) */
    private static final Instant POSTED = Instant.parse("2026-10-23T00:00:00Z");

    /** 새 쿠폰 안내: 코드 표와 선물 표가 따로 있고, 본문에 사용 기한이 문장으로 나뉘어 있다 */
    private static final String ANNOUNCEMENT = """
            <p>📣 아..아..!! 샬레행정실에서 선생님께 행사를 안내드립니다~</p>
            <p>🔹 행사 기간</p><p>- 10월 23일(금) 오후 7시 ~ 11월 9일(월) 오후 11시 59분</p>
            <table><tbody>
              <tr><td><p><span>꽃잎을 따라 MV 공개 기념 쿠폰 번호</span></p></td></tr>
              <tr><td><p><strong>HANAWOTADOTTE</strong></p></td></tr>
            </tbody></table>
            <p>🔹 행사 선물</p>
            <table><tbody>
              <tr><td><p>꽃잎을 따라 MV 공개 기념 선물</p></td></tr>
              <tr><td><p>청휘석 600개</p></td></tr>
            </tbody></table>
            <p>🔹 쿠폰 사용 안내</p>
            <p>- <span>쿠폰 번호는</span> <b>11월 9일(월) 오후 11시 59분</b>까지 계정당 1회 입력 및 사용할 수 있습니다.</p>
            <p>(1) Android 기기, STEAM 클라이언트 이용 시: 게임 내 [계정] &gt; [쿠폰 선택]</p>
            """;

    /** 유효 기간 안내: "쿠폰 번호 | 보상" 표에 코드와 보상이 한 줄씩 */
    private static final String REMINDER = """
            <p>[마법소녀 헤비캘리버 업데이트 기념 특별 쿠폰 3종 유효 기간 안내]</p>
            <table><tbody>
              <tr><td><p>쿠폰 번호</p></td><td><p>보상</p></td></tr>
              <tr><td><p>MAGICALVIGILANTE</p></td><td><p>선물 선택 상자 5개</p><p>최상급 강화석 10개<br>상급 강화석 50개</p></td></tr>
              <tr><td><p>BOLTCATCH831</p></td><td><p>T9 장비 설계도 선택 상자 30개</p></td></tr>
              <tr><td><p>HEAVYCALIBER310</p></td><td><p>&nbsp;</p><p>청휘석 600개</p></td></tr>
            </tbody></table>
            <p>- 각 쿠폰 번호는 3월 24일(화) 오전 10시 59분까지 계정당 1회 입력 및 사용할 수 있습니다.</p>
            """;

    @Test
    void readsAnAnnouncementWithASeparateRewardTable() {
        List<NexonCouponParser.Coupon> coupons = NexonCouponParser.parse("‘꽃잎을 따라’ 공개 기념 특별 선물!", ANNOUNCEMENT, POSTED);

        assertThat(coupons).containsExactly(new NexonCouponParser.Coupon("HANAWOTADOTTE", List.of("청휘석 600개"),
                // 11월 9일 오후 11시 59분(한국 시간)이 끝날 때까지
                Instant.parse("2026-11-09T15:00:00Z")));
    }

    @Test
    void readsEveryCodeOfAReminderTableWithItsOwnRewards() {
        List<NexonCouponParser.Coupon> coupons = NexonCouponParser.parse("쿠폰 3종 유효 기간 안내 (~3/24 10:59)", REMINDER,
                Instant.parse("2026-03-20T01:30:00Z"));

        Instant until = Instant.parse("2026-03-24T02:00:00Z");
        assertThat(coupons).containsExactly(
                new NexonCouponParser.Coupon("MAGICALVIGILANTE", List.of("선물 선택 상자 5개", "최상급 강화석 10개", "상급 강화석 50개"), until),
                new NexonCouponParser.Coupon("BOLTCATCH831", List.of("T9 장비 설계도 선택 상자 30개"), until),
                new NexonCouponParser.Coupon("HEAVYCALIBER310", List.of("청휘석 600개"), until));
    }

    @Test
    void ignoresNoticesWithoutCouponNumbers() {
        // 쿠폰 이야기가 없는 공지의 영문 대문자 칸(이벤트 이름 등)은 코드로 보지 않는다
        String maintenance = """
                <table><tbody><tr><td><p>점검 시간</p></td><td><p>오전 6시 ~ 오전 11시</p></td></tr>
                <tr><td><p>PREMIUMDASH</p></td><td><p>모집</p></td></tr></tbody></table>""";
        assertThat(NexonCouponParser.parse("10/27(화) 정기 점검 안내", maintenance, POSTED)).isEmpty();
        assertThat(NexonCouponParser.parse("제목", null, POSTED)).isEmpty();
    }

    @Test
    void ignoresUppercaseCellsOutsideTheCouponTable() {
        String html = """
                <table><tbody><tr><td><p>협업 브랜드</p></td></tr><tr><td><p>GSRETAIL25</p></td></tr></tbody></table>
                <p>쿠폰 번호: SPRINGGIFT26 을 입력해 주세요.</p>
                <p>쿠폰 번호는 4월 1일(수)까지 사용할 수 있습니다.</p>""";

        List<NexonCouponParser.Coupon> coupons = NexonCouponParser.parse("이벤트", html, Instant.parse("2026-03-25T00:00:00Z"));

        // 표 칸의 GSRETAIL25는 쿠폰 표가 아니라서 빼고, 문장의 "쿠폰 번호: …"는 읽는다. 시각이 없으면 그날 끝까지
        assertThat(coupons).containsExactly(new NexonCouponParser.Coupon("SPRINGGIFT26", List.of(), Instant.parse("2026-04-01T15:00:00Z")));
    }

    @Test
    void fallsBackToTheTitleAndThenToTheEventPeriodForTheDeadline() {
        Instant posted = Instant.parse("2026-08-21T00:00:00Z");
        assertThat(NexonCouponParser.expiry("쿠폰 유효 기간 안내 (~8/25 23:59)", "본문", posted))
                .isEqualTo(Instant.parse("2026-08-25T15:00:00Z"));
        // 날짜만 있으면 그날 끝까지
        assertThat(NexonCouponParser.expiry("가구 쿠폰 유효 기간 안내 (~6/30)", "본문", Instant.parse("2026-06-26T00:00:00Z")))
                .isEqualTo(Instant.parse("2026-06-30T15:00:00Z"));
        assertThat(NexonCouponParser.expiry("특별 선물!", "행사 기간 - 10월 23일(금) 오후 7시 ~ 11월 9일(월) 오후 11시 59분", posted))
                .isEqualTo(Instant.parse("2026-11-09T15:00:00Z"));
        assertThat(NexonCouponParser.expiry("특별 선물!", "기한 없는 본문", posted)).isNull();
    }

    @Test
    void readsTheHourInKoreanTimeOfDay() {
        Instant posted = Instant.parse("2026-05-01T00:00:00Z");
        assertThat(NexonCouponParser.expiry("", "쿠폰 번호는 5월 3일(일) 낮 12시까지", posted)).isEqualTo(Instant.parse("2026-05-03T03:00:00Z"));
        assertThat(NexonCouponParser.expiry("", "쿠폰 번호는 5월 3일(일) 오전 12시까지", posted)).isEqualTo(Instant.parse("2026-05-02T15:00:00Z"));
        assertThat(NexonCouponParser.expiry("", "쿠폰 번호는 5월 3일(일) 오후 3시 30분까지", posted))
                .isEqualTo(Instant.parse("2026-05-03T06:31:00Z"));
    }

    @Test
    void movesDatesEarlierThanThePostToTheNextYear() {
        // 12월 말 공지의 "1월 5일"은 다음 해
        assertThat(NexonCouponParser.expiry("", "쿠폰 번호는 1월 5일(화) 오후 11시 59분까지", Instant.parse("2026-12-24T00:00:00Z")))
                .isEqualTo(Instant.parse("2027-01-05T15:00:00Z"));
        // 공지 며칠 전 날짜(이미 끝난 쿠폰을 늦게 알린 경우)는 그해 그대로
        assertThat(NexonCouponParser.expiry("", "쿠폰 번호는 10월 9일(금) 오후 11시 59분까지", Instant.parse("2026-10-20T00:00:00Z")))
                .isEqualTo(Instant.parse("2026-10-09T15:00:00Z"));
        // 없는 날짜는 기한 없음
        assertThat(NexonCouponParser.expiry("", "쿠폰 번호는 2월 30일 오후 11시 59분까지", Instant.parse("2026-02-01T00:00:00Z"))).isNull();
    }
}
