package io.github.mb8019.warpluck.eternalreturn;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

class EternalReturnCouponsTest {

    /** 실제 스팀 공지(한국어판) 18편을 줄여 둔 자료 (2026-11-15에 받은 것: 쿠폰 공지, 방송 안내, 쿠폰이 아닌 공지) */
    static String fixture() {
        try {
            return Files.readString(Path.of("src/test/resources/eternalreturn/events-ko.json"), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static List<EternalReturnNotices.Notice> notices() {
        return EternalReturnNotices.parse(JsonMapper.shared().readTree(fixture()), 1049590);
    }

    @Test
    void readsCouponsFromRealNotices() {
        List<String> found = new ArrayList<>();
        for (EternalReturnNotices.Notice notice : notices()) {
            for (EternalReturnCoupons.Coupon coupon : EternalReturnCoupons.parse(notice.lines(), notice.postedAt())) {
                found.add(coupon.code() + " " + coupon.expiresAt() + " " + coupon.rewards().size());
            }
        }
        // 친구 초대 보너스 쿠폰, 자동으로 붙는 할인 쿠폰, 방송 안내, 스트리머 방송 공지에는 번호가 없어서 빠진다
        assertThat(found).containsExactlyInAnyOrder(
                // "2026.11.10(화) 23:59 (KST)까지": 그 분이 끝날 때까지 (보상은 이미지라 없음)
                "SEASON13GLORY 2026-11-10T15:00:00Z 0",
                "DEVGIFT2U 2026-11-10T15:00:00Z 3",
                // 연도 없는 "10월 19일 05:00 (KST)까지"
                "BUNNYSUA1015 2026-10-18T20:00:00Z 4",
                // 기한이 이미지에만 있다
                "ERGIFTBOX null 0",
                "GOS12SAILING 2026-09-10T00:00:00Z 6",
                // 보상이 번호보다 먼저, "등록 기간: … [c]까지[/c]"
                "S12RANKFIXED 2026-08-19T15:00:00Z 1",
                "GOS12SAILING 2026-09-10T00:00:00Z 6",
                "GOODGOOD 2026-08-04T15:00:00Z 0",
                "ERBW2026 2026-08-06T02:00:00Z 3",
                // "7월 16일(목) 오전 11시 ~ 7월 23일(목) 오전 11시까지", 보상 줄은 "리워드 :"
                "SPECIALWEEK3RD 2026-07-23T02:00:00Z 2",
                // "2026년 8월 6일(목) 점검 전까지": 그날 정기 점검(오전 11시) 전
                "THX3RDANNIVERSARY 2026-08-06T02:00:00Z 8",
                "BIANCA20260723 2026-07-23T02:00:00Z 6",
                "2026ERSUMMER 2026-06-11T15:00:00Z 4");
    }

    @Test
    void rewardsKeepThousandsAndParentheses() {
        assertThat(EternalReturnCoupons.rewards("300 이벤트 NP (3일), 2,000 A-Coin, 연구소 데이터 박스 1개 + XP 부스트 (1일, 즉시)"))
                .containsExactly("300 이벤트 NP (3일)", "2,000 A-Coin", "연구소 데이터 박스 1개", "XP 부스트 (1일, 즉시)");
        assertThat(EternalReturnCoupons.rewards("200이벤트NP(3일) + 연구소 데이터 박스")).containsExactly("200이벤트NP(3일)", "연구소 데이터 박스");
    }

    @Test
    void deadlineFormats() {
        LocalDate posted = LocalDate.of(2026, 11, 3);
        assertThat(EternalReturnCoupons.deadline("2026.11.10(화) 23:59 (KST)까지", posted)).isEqualTo(Instant.parse("2026-11-10T15:00:00Z"));
        assertThat(EternalReturnCoupons.deadline("11월 10일 05:00 (KST)까지", posted)).isEqualTo(Instant.parse("2026-11-09T20:00:00Z"));
        assertThat(EternalReturnCoupons.deadline("11월 10일(화) 오후 11시 59분까지", posted)).isEqualTo(Instant.parse("2026-11-10T15:00:00Z"));
        assertThat(EternalReturnCoupons.deadline("2026년 11월 12일(목) 점검 전까지", posted)).isEqualTo(Instant.parse("2026-11-12T02:00:00Z"));
        // 시각이 없으면 그날 끝까지
        assertThat(EternalReturnCoupons.deadline("2026-11-20", posted)).isEqualTo(Instant.parse("2026-11-20T15:00:00Z"));
        assertThat(EternalReturnCoupons.deadline("11/20까지", posted)).isEqualTo(Instant.parse("2026-11-20T15:00:00Z"));
        // 연말 공지의 1월은 다음 해
        assertThat(EternalReturnCoupons.deadline("1월 5일 11:00 (KST)까지", LocalDate.of(2026, 12, 20))).isEqualTo(Instant.parse("2027-01-05T02:00:00Z"));
        assertThat(EternalReturnCoupons.deadline("추후 안내", posted)).isNull();
        assertThat(EternalReturnCoupons.deadline("2026.13.40 10:00", posted)).isNull();
        assertThat(EternalReturnCoupons.deadline("2026.11.10 25:00", posted)).isNull();
        assertThat(EternalReturnCoupons.deadline(null, posted)).isNull();
    }

    @Test
    void oddTextReadsNothing() {
        Instant posted = Instant.parse("2026-11-03T00:00:00Z");
        assertThat(EternalReturnCoupons.parse(null, posted)).isEmpty();
        assertThat(EternalReturnCoupons.parse(List.of("쿠폰 번호는 인게임 [옵션] → [서비스] → [쿠폰] 입력란에 입력 가능합니다.", "쿠폰 번호: 가나다"), posted)).isEmpty();
        // 같은 공지에 같은 번호가 두 번 나오면 하나, 소문자는 대문자로
        assertThat(EternalReturnCoupons.parse(List.of("쿠폰 번호: abc123", "쿠폰 코드 : ABC123"), posted)).extracting(EternalReturnCoupons.Coupon::code)
                .containsExactly("ABC123");
        // 다음 쿠폰의 기한을 빌려 오지 않는다
        assertThat(EternalReturnCoupons.parse(List.of("쿠폰 번호: FIRST1", "쿠폰 번호: SECOND2", "쿠폰 유효 기간: 11월 20일 23:59까지"), posted))
                .extracting(EternalReturnCoupons.Coupon::code, EternalReturnCoupons.Coupon::expiresAt)
                .containsExactly(tuple("FIRST1", null), tuple("SECOND2", Instant.parse("2026-11-20T15:00:00Z")));
        assertThat(EternalReturnNotices.parse(JsonMapper.shared().readTree("{\"events\":[{\"gid\":\"../x\",\"announcement_body\":{\"body\":\"x\"}}]}"), 1)).isEmpty();
        assertThat(EternalReturnNotices.parse(null, 1)).isEmpty();
        assertThat(EternalReturnNotices.lines("[p]가[b]나[/b][/p][list][*]다\\[라][/*][/list]")).containsExactly("가나", "다[라]");
    }
}
