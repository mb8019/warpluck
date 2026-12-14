package io.github.mb8019.warpluck.silverpalace;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import io.github.mb8019.warpluck.codes.RedeemCodes;

class SilverPalaceCodeServiceTest {

    private static final String REDEEM = "https://silverpalace.elementagames.com/special/gift/";
    private static final String NOTICE = "https://silverpalace.elementagames.com/ko-kr/newsDetail?id=230";

    private static SilverPalaceProperties.Code code(String code, String expiresAt, String... rewards) {
        return new SilverPalaceProperties.Code(code, Arrays.asList(rewards), expiresAt, NOTICE);
    }

    private static SilverPalaceCodeService service(String now, boolean enabled, String redeemUrl, SilverPalaceProperties.Code... codes) {
        return new SilverPalaceCodeService(new SilverPalaceProperties(enabled, redeemUrl, Arrays.asList(codes)),
                Clock.fixed(Instant.parse(now), ZoneOffset.UTC));
    }

    @Test
    void givesTheConfiguredCodeUntilItEnds() {
        // 12월 21일 23:59(UTC+8)까지: 그 분이 끝나는 12월 22일 0시(UTC+8) = 12월 21일 16:00 UTC
        SilverPalaceProperties.Code launch = code("SILVERPALACE1214", "2026-12-22T00:00:00+08:00", "리액터 결정 1,600", "온스 30,000");

        RedeemCodes live = service("2026-12-21T15:59:59Z", true, REDEEM, launch).codes();
        assertThat(live.game()).isEqualTo("silverpalace");
        assertThat(live.supported()).isTrue();
        assertThat(live.stale()).isFalse();
        assertThat(live.checkedAt()).isEqualTo(Instant.parse("2026-12-21T15:59:59Z"));
        assertThat(live.codes()).containsExactly(new RedeemCodes.Code("SILVERPALACE1214", List.of("리액터 결정 1,600", "온스 30,000"), REDEEM,
                Instant.parse("2026-12-21T16:00:00Z"), NOTICE));

        // 끝난 순간부터는 빈 목록 (받은 목록이기는 하다)
        RedeemCodes ended = service("2026-12-21T16:00:00Z", true, REDEEM, launch).codes();
        assertThat(ended.codes()).isEmpty();
        assertThat(ended.checkedAt()).isNotNull();
    }

    @Test
    void theOtherWaysToAskGiveTheSameList() {
        SilverPalaceCodeService service = service("2026-12-14T03:00:00Z", true, REDEEM, code("SILVERPALACE1214", "2026-12-22T00:00:00+08:00"));
        assertThat(service.codes(Duration.ofMinutes(20))).isEqualTo(service.codes());
        assertThat(service.codes(null)).isEqualTo(service.codes());
        assertThat(service.codesForPage()).isEqualTo(service.codes());
    }

    @Test
    void ignoresCodesThatAreNotUsable() {
        RedeemCodes list = service("2026-12-14T03:00:00Z", true, REDEEM,
                // 소문자와 앞뒤 빈칸은 다듬는다
                code("  welcome2026 ", " 2026-12-31T23:59:00+09:00 ", " 온스 100 ", " ", null),
                // 만료 시각이 없거나 읽을 수 없으면 쓰지 않는다 (지우는 것을 잊어도 영영 남지 않게)
                code("NOEXPIRY", null),
                code("BADEXPIRY", "12월 21일"),
                code("DATEONLY", "2026-12-21"),
                // 코드 모양이 아닌 것
                code("has space", "2026-12-31T00:00:00Z"),
                code("<script>", "2026-12-31T00:00:00Z"),
                code("ABC", "2026-12-31T00:00:00Z"),
                code("A".repeat(33), "2026-12-31T00:00:00Z"),
                code("", "2026-12-31T00:00:00Z"),
                code(null, "2026-12-31T00:00:00Z"),
                null,
                // 같은 코드는 먼저 것만
                code("WELCOME2026", "2027-01-31T00:00:00Z", "다른 보상")).codes();

        assertThat(list.codes()).containsExactly(new RedeemCodes.Code("WELCOME2026", List.of("온스 100"), REDEEM,
                Instant.parse("2026-12-31T14:59:00Z"), NOTICE));
    }

    @Test
    void keepsOnlyHttpsLinks() {
        for (String bad : new String[] {"http://silverpalace.elementagames.com/special/gift/", "javascript:alert(1)", "//evil.example", "교환 페이지",
                "https://", " ", null}) {
            RedeemCodes list = service("2026-12-14T03:00:00Z", true, bad,
                    new SilverPalaceProperties.Code("SILVERPALACE1214", null, "2026-12-22T00:00:00+08:00", bad)).codes();
            assertThat(list.codes()).as(String.valueOf(bad)).containsExactly(
                    new RedeemCodes.Code("SILVERPALACE1214", List.of(), null, Instant.parse("2026-12-21T16:00:00Z"), null));
        }
    }

    @Test
    void anEmptyOrMissingListIsAnEmptyCheckedList() {
        RedeemCodes none = new SilverPalaceCodeService(new SilverPalaceProperties(true, REDEEM, null),
                Clock.fixed(Instant.parse("2026-12-14T03:00:00Z"), ZoneOffset.UTC)).codes();
        assertThat(none.codes()).isEmpty();
        assertThat(none.checkedAt()).isEqualTo(Instant.parse("2026-12-14T03:00:00Z"));
    }

    @Test
    void turnedOffLooksLikeAListNeverFetched() {
        // 알림과 오늘 한눈에는 받은 적 없는 목록을 건너뛴다
        RedeemCodes off = service("2026-12-14T03:00:00Z", false, REDEEM, code("SILVERPALACE1214", "2026-12-22T00:00:00+08:00")).codes();
        assertThat(off.codes()).isEmpty();
        assertThat(off.checkedAt()).isNull();
        assertThat(off.game()).isEqualTo("silverpalace");
    }
}
