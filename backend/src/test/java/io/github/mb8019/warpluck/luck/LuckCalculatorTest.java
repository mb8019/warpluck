package io.github.mb8019.warpluck.luck;

import static io.github.mb8019.warpluck.luck.LuckCalculator.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.Arrays;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;

class LuckCalculatorTest {

    @Test
    void pityDistributionSumsToOne() {
        assertThat(Arrays.stream(pityDistribution(BannerModel.CHARACTER)).sum()).isCloseTo(1.0, within(1e-12));
        assertThat(Arrays.stream(pityDistribution(BannerModel.LIGHT_CONE)).sum()).isCloseTo(1.0, within(1e-12));
    }

    @Test
    void modelReproducesOfficialConsolidatedRates() {
        // 공지된 종합 확률: 캐릭터 1.6%, 광추 1.87% (= 1 / 평균 획득 횟수)
        assertThat(1 / expectedValue(pityDistribution(BannerModel.CHARACTER))).isCloseTo(0.016, within(0.0002));
        assertThat(1 / expectedValue(pityDistribution(BannerModel.LIGHT_CONE))).isCloseTo(0.0187, within(0.0002));
    }

    @Test
    void singleFiveStarBeforeSoftPityMatchesClosedForm() {
        // 소프트 천장 전에는 확률이 0.6%로 일정하므로 P(T < 30) = 1 - 0.994^29, P(T = 30) = 0.994^29 × 0.006
        double less = 1 - Math.pow(0.994, 29);
        double equal = Math.pow(0.994, 29) * 0.006;
        assertThat(pityTopPercent(BannerModel.CHARACTER, 1, 30)).isCloseTo((less + equal / 2) * 100, within(1e-9));
    }

    @Test
    void averageLuckLandsInTheMiddle() {
        assertThat(pityTopPercent(BannerModel.CHARACTER, 10, 623)).isBetween(40.0, 60.0);
        assertThat(pityTopPercent(BannerModel.CHARACTER, 5, 225)).isLessThan(10.0);
        assertThat(pityTopPercent(BannerModel.CHARACTER, 10, 700)).isGreaterThan(80.0);
    }

    @Test
    void exactPercentileMatchesMonteCarloSimulation() {
        BannerModel model = BannerModel.CHARACTER;
        int fiveStars = 3;
        int total = 150;
        Random random = new Random(42);
        int players = 200_000;
        double luckier = 0;
        for (int p = 0; p < players; p++) {
            int sum = 0;
            for (int i = 0; i < fiveStars; i++) {
                int n = 1;
                while (random.nextDouble() >= model.rate(n)) {
                    n++;
                }
                sum += n;
            }
            luckier += sum < total ? 1 : sum == total ? 0.5 : 0;
        }
        assertThat(pityTopPercent(model, fiveStars, total)).isCloseTo(luckier / players * 100, within(0.3));
    }

    @Test
    void truncatingAboveTotalKeepsResultExact() {
        double[] pmf = pityDistribution(BannerModel.CHARACTER);
        double full = topPercent(sumOf(pmf, 5, Integer.MAX_VALUE), 280);
        double truncated = topPercent(sumOf(pmf, 5, 280), 280);
        assertThat(truncated).isCloseTo(full, within(1e-9));
    }

    @Test
    void combinedPercentileWithOnePoolEqualsSinglePool() {
        double combined = combinedTopPercent(List.of(new PoolOutcome(BannerModel.LIGHT_CONE, 4)), 200);
        assertThat(combined).isCloseTo(pityTopPercent(BannerModel.LIGHT_CONE, 4, 200), within(1e-9));
    }

    @Test
    void featuredCostsOneAndAHalfFiveStarsOnAverageForCharacters() {
        double perFiveStar = expectedValue(pityDistribution(BannerModel.CHARACTER));
        assertThat(expectedValue(featuredDistribution(BannerModel.CHARACTER))).isCloseTo(perFiveStar * 1.5, within(1e-9));
        assertThat(Arrays.stream(featuredDistribution(BannerModel.LIGHT_CONE)).sum()).isCloseTo(1.0, within(1e-12));
    }

    @Test
    void coinPercentileUsesMidRank() {
        // 8번 중 6번 승리: P(7) + P(8) + P(6) / 2 = (8 + 1 + 14) / 256
        assertThat(coinTopPercent(8, 6, 0.5)).isCloseTo(23.0 / 256 * 100, within(1e-9));
        assertThat(coinTopPercent(4, 2, 0.5)).isCloseTo(50.0, within(1e-9));
        // 광추 75/25에서는 4전 4승도 그렇게 드물지 않다
        assertThat(coinTopPercent(4, 4, 0.75)).isCloseTo(0.75 * 0.75 * 0.75 * 0.75 / 2 * 100, within(1e-9));
    }
}
