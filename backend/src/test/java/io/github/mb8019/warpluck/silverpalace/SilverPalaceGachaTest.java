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
    void combinedRatesAreCloseToTheOfficialNotice() {
        // 공지: 한정 공연 1.4%, 한정 독백 1.5%, 상설 1.8% (확정 획득 포함)
        assertThat(SilverPalaceGacha.LIMITED_CHARACTER.officialRate()).isEqualTo(0.014);
        assertThat(SilverPalaceGacha.LIMITED_WEAPON.officialRate()).isEqualTo(0.015);
        assertThat(SilverPalaceGacha.STANDARD_CHARACTER.officialRate()).isEqualTo(0.018);
        assertThat(SilverPalaceGacha.STANDARD_WEAPON.officialRate()).isEqualTo(0.018);
        // 공지의 구간(66번째부터, 확정 앞 순번의 확률)을 고르게 오른다고 보고 계산한 값. 손으로 따로 구한 값과 견준다:
        // 한정 독백 1.528%·상설 1.813%는 공지의 숫자로 반올림되고, 한정 공연 1.490%는 공지보다 0.09%p 높다
        assertThat(combinedRate(SilverPalaceGacha.LIMITED_CHARACTER.model())).isCloseTo(0.0149010, within(1e-6));
        assertThat(combinedRate(SilverPalaceGacha.LIMITED_WEAPON.model())).isCloseTo(0.0152812, within(1e-6));
        assertThat(combinedRate(SilverPalaceGacha.STANDARD_CHARACTER.model())).isCloseTo(0.0181319, within(1e-6));
        assertThat(combinedRate(SilverPalaceGacha.STANDARD_WEAPON.model())).isCloseTo(0.0181319, within(1e-6));
        for (SilverPalaceGacha.Banner banner : SilverPalaceGacha.BANNERS) {
            assertThat(combinedRate(banner.model())).as(banner.label()).isCloseTo(banner.officialRate(), within(0.001));
        }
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
    void theRateRisesFromThe66thAsTheNoticeSays() {
        // 공지 378: 66번째부터 매회 오르고 한정 공연은 99번째에 30%, 한정 독백은 79번째에 14.4%, 상설은 79번째에 35.8%
        assertThat(SilverPalaceGacha.LIMITED_CHARACTER.model().rate(99)).isCloseTo(0.30, within(1e-12));
        assertThat(SilverPalaceGacha.LIMITED_WEAPON.model().rate(79)).isCloseTo(0.144, within(1e-12));
        assertThat(SilverPalaceGacha.STANDARD_CHARACTER.model().rate(79)).isCloseTo(0.358, within(1e-12));
        assertThat(SilverPalaceGacha.STANDARD_WEAPON.model().rate(79)).isCloseTo(0.358, within(1e-12));
        // 고르게 오르면 한정 독백은 한 번에 1%p, 상설은 2.5%p
        assertThat(SilverPalaceGacha.LIMITED_WEAPON.model().rate(66)).isCloseTo(0.014, within(1e-12));
        assertThat(SilverPalaceGacha.STANDARD_WEAPON.model().rate(67)).isCloseTo(0.058, within(1e-12));
        for (SilverPalaceGacha.Banner banner : SilverPalaceGacha.BANNERS) {
            BannerModel model = banner.model();
            int hard = model.hardPity();
            assertThat(model.softPityStart()).isEqualTo(66);
            for (int n = 1; n < 66; n++) {
                assertThat(model.rate(n)).as("%s %d번째", banner.label(), n).isEqualTo(model.baseRate());
            }
            double step = model.rate(66) - model.baseRate();
            assertThat(step).isGreaterThan(0.0);
            for (int n = 66; n < hard; n++) {
                assertThat(model.rate(n)).as("%s %d번째", banner.label(), n).isCloseTo(model.baseRate() + step * (n - 65), within(1e-12));
                assertThat(model.rate(n)).isLessThan(1.0);
            }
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
