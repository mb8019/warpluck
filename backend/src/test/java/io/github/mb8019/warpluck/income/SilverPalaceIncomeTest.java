package io.github.mb8019.warpluck.income;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import org.junit.jupiter.api.Test;

class SilverPalaceIncomeTest {

    @Test
    void givesOnlyWhatTheNoticesStateForTheLaunchVersion() {
        IncomeReport report = SilverPalaceIncome.report(IncomeTable.load("silverpalace"));

        assertThat(report.game()).isEqualTo("silverpalace");
        assertThat(report.currency()).isEqualTo("리액터 결정");
        assertThat(report.pullCost()).isEqualTo(160);
        assertThat(report.reset()).isEqualTo(new IncomeReport.Reset(8, 4, 1));
        assertThat(report.versions()).hasSize(1);
        IncomeReport.Version version = report.versions().get(0);
        // 2026/12/14 12:00(KST) 정식 출시 ~ 2027/01/25 06:59(KST)
        assertThat(version.version()).isEqualTo("1.0");
        assertThat(version.startsAt()).isEqualTo(Instant.parse("2026-12-14T03:00:00Z"));
        assertThat(version.endsAt()).isEqualTo(Instant.parse("2027-01-24T22:00:00Z"));
        assertThat(version.upcoming()).isFalse();
        assertThat(version.detailed()).isTrue();
        assertThat(version.items()).extracting(IncomeReport.Item::id).containsExactly("gift-welcome", "gift-opening", "gift-pity-fix",
                "gift-fix-1218", "gift-fix-1224", "gift-fix-1231", "gift-sorry-1231", "gift-code", "paid-pass");
        // 공지에 숫자가 없는 것(날마다·주마다, 월정액)은 만들지 않는다
        assertThat(version.items()).allSatisfy(item -> {
            assertThat(item.kind()).isEqualTo("once");
            assertThat(item.basis()).isEqualTo("fixed");
        });
        // 무과금: 환영 선물 탄환 30 + 개막 출석 10 + 카운트 오류 보상 20 + 코드 1,600 + 오류 수정 보상 100씩 세 번 + 추가 사과 보상 300
        assertThat(version.items().stream().filter(item -> item.paid() == null).mapToInt(IncomeReport.Item::tickets).sum()).isEqualTo(60);
        assertThat(version.items().stream().filter(item -> item.paid() == null).mapToInt(IncomeReport.Item::jade).sum()).isEqualTo(2_200);
        IncomeReport.Item pass = version.items().get(8);
        assertThat(pass.paid()).isEqualTo("pass");
        assertThat(pass.jade()).isEqualTo(680);
        assertThat(pass.tickets()).isEqualTo(5);
    }
}
