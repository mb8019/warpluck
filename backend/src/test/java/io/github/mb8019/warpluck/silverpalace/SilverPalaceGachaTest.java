package io.github.mb8019.warpluck.silverpalace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.Arrays;

import org.junit.jupiter.api.Test;

import io.github.mb8019.warpluck.luck.BannerModel;
import io.github.mb8019.warpluck.luck.LuckCalculator;

class SilverPalaceGachaTest {

    /** 모델의 종합 확률: 1 ÷ (한 개를 얻는 데 드는 평균 횟수) */
    private static double combinedRate(BannerModel model) {
        return 1.0 / LuckCalculator.expectedValue(LuckCalculator.pityDistribution(model));
    }

    @Test
    void combinedRatesMatchTheOfficialNotice() {
        // 공지: 한정 공연 1.4%, 한정 독백 1.5%, 상설 1.8% (확정 획득 포함). 어림한 구간으로 계산한 값이 0.01%p 안에서 같아야 한다
        for (SilverPalaceGacha.Banner banner : SilverPalaceGacha.BANNERS) {
            assertThat(combinedRate(banner.model())).as(banner.label()).isCloseTo(banner.officialRate(), within(0.0001));
        }
        assertThat(SilverPalaceGacha.LIMITED_CHARACTER.officialRate()).isEqualTo(0.014);
        assertThat(SilverPalaceGacha.LIMITED_WEAPON.officialRate()).isEqualTo(0.015);
        assertThat(SilverPalaceGacha.STANDARD_CHARACTER.officialRate()).isEqualTo(0.018);
        assertThat(SilverPalaceGacha.STANDARD_WEAPON.officialRate()).isEqualTo(0.018);
    }

    @Test
    void baseRatesAndGuaranteesAreTheOfficialOnes() {
        assertThat(SilverPalaceGacha.LIMITED_CHARACTER.model().baseRate()).isEqualTo(0.004);
        assertThat(SilverPalaceGacha.LIMITED_CHARACTER.hardPity()).isEqualTo(100);
        assertThat(SilverPalaceGacha.LIMITED_WEAPON.model().baseRate()).isEqualTo(0.004);
        assertThat(SilverPalaceGacha.LIMITED_WEAPON.hardPity()).isEqualTo(80);
        assertThat(SilverPalaceGacha.STANDARD_CHARACTER.model().baseRate()).isEqualTo(0.008);
        assertThat(SilverPalaceGacha.STANDARD_CHARACTER.hardPity()).isEqualTo(80);
        assertThat(SilverPalaceGacha.STANDARD_WEAPON.model().baseRate()).isEqualTo(0.008);
        assertThat(SilverPalaceGacha.STANDARD_WEAPON.hardPity()).isEqualTo(80);
    }

    @Test
    void theRateStaysAtBaseThenRisesEvenlyToTheGuarantee() {
        for (SilverPalaceGacha.Banner banner : SilverPalaceGacha.BANNERS) {
            BannerModel model = banner.model();
            int start = model.softPityStart();
            int hard = model.hardPity();
            for (int n = 1; n < start; n++) {
                assertThat(model.rate(n)).as("%s %d번째", banner.label(), n).isEqualTo(model.baseRate());
            }
            double step = model.rate(start) - model.baseRate();
            assertThat(step).isGreaterThan(0.0);
            for (int n = start; n < hard; n++) {
                assertThat(model.rate(n)).as("%s %d번째", banner.label(), n).isCloseTo(model.baseRate() + step * (n - start + 1), within(1e-12));
                assertThat(model.rate(n)).isLessThan(1.0);
            }
            // 확정 순번에 딱 100%가 되는 기울기
            assertThat(model.baseRate() + step * (hard - start + 1)).isCloseTo(1.0, within(1e-12));
            assertThat(model.rate(hard)).isEqualTo(1.0);
            double[] pmf = LuckCalculator.pityDistribution(model);
            assertThat(pmf).hasSize(hard + 1);
            assertThat(Arrays.stream(pmf).sum()).isCloseTo(1.0, within(1e-12));
        }
    }

    @Test
    void aFlatRateAloneWouldFallShortOfTheOfficialCombinedRate() {
        // 기본 확률과 확정 횟수만으로는 공지의 종합 확률이 안 나온다: 그래서 오르는 구간을 둔다
        assertThat(combinedRate(new BannerModel(0.004, 100, 0.0, 100, 1.0))).isCloseTo(0.012113, within(1e-6));
        assertThat(combinedRate(new BannerModel(0.008, 80, 0.0, 80, 1.0))).isCloseTo(0.016875, within(1e-6));
    }

    @Test
    void findsBannersByKind() {
        assertThat(SilverPalaceGacha.BANNERS).extracting(SilverPalaceGacha.Banner::kind)
                .containsExactly("LIMITED_CHARACTER", "LIMITED_WEAPON", "STANDARD_CHARACTER", "STANDARD_WEAPON");
        assertThat(SilverPalaceGacha.banner("LIMITED_WEAPON")).contains(SilverPalaceGacha.LIMITED_WEAPON);
        assertThat(SilverPalaceGacha.banner("DEBUT")).isEmpty();
        assertThat(SilverPalaceGacha.banner(null)).isEmpty();
    }
}
