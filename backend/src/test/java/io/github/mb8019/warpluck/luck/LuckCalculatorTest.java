package io.github.mb8019.warpluck.luck;

import static io.github.mb8019.warpluck.luck.LuckCalculator.*;
import io.github.mb8019.warpluck.luck.LuckCalculator.WeightedPercentile;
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
    void everyGameModelReproducesItsOfficialConsolidatedRate() {
        // 공지된 종합 확률: 캐릭터형 1.6%, 원신 무기 1.85%, 스타레일 광추 1.87%, 젠레스 W-엔진·Bangboo 2.0%
        java.util.Map<String, Double> official = java.util.Map.of(
                "genshin/CHARACTER_EVENT", 0.016, "genshin/WEAPON_EVENT", 0.0185, "genshin/STANDARD", 0.016,
                "starrail/CHARACTER_EVENT", 0.016, "starrail/LIGHT_CONE_EVENT", 0.0187, "starrail/STANDARD", 0.016,
                "zzz/AGENT_EVENT", 0.016, "zzz/W_ENGINE_EVENT", 0.02, "zzz/STANDARD", 0.016, "zzz/BANGBOO", 0.02);
        for (io.github.mb8019.warpluck.game.Game game : io.github.mb8019.warpluck.game.Game.values()) {
            for (io.github.mb8019.warpluck.game.BannerType banner : game.banners()) {
                Double rate = official.get(game.slug() + "/" + banner.key());
                if (rate == null) {
                    continue;
                }
                assertThat(1 / expectedValue(pityDistribution(banner.model())))
                        .as(game.slug() + "/" + banner.key())
                        .isCloseTo(rate, within(0.0005));
            }
        }
    }

    @Test
    void noFiveStarYetMatchesClosedForm() {
        // 30회 동안 5성이 없을 확률은 0.994^30. 그보다 운이 좋은 사람은 그 밖의 전부, 같은 사람은 절반
        double nothing = Math.pow(0.994, 30);
        assertThat(pityTopPercent(BannerModel.CHARACTER, 0, 0, 30)).isCloseTo((1 - nothing / 2) * 100, within(1e-9));
    }

    @Test
    void fasterAndMoreFiveStarsAreLuckier() {
        assertThat(pityTopPercent(BannerModel.CHARACTER, 5, 225, 225)).isLessThan(15.0);
        assertThat(pityTopPercent(BannerModel.CHARACTER, 10, 623, 623)).isBetween(30.0, 70.0);
        assertThat(pityTopPercent(BannerModel.CHARACTER, 10, 700, 700)).isGreaterThan(70.0);
        // 같은 300회에서 5성 5개 > 4개, 같은 4개라면 더 빨리 얻은 쪽이 운이 좋다
        assertThat(pityTopPercent(BannerModel.CHARACTER, 5, 290, 300))
                .isLessThan(pityTopPercent(BannerModel.CHARACTER, 4, 200, 300));
        assertThat(pityTopPercent(BannerModel.CHARACTER, 4, 200, 300))
                .isLessThan(pityTopPercent(BannerModel.CHARACTER, 4, 280, 300));
    }

    @Test
    void exactPercentileMatchesMonteCarloSimulation() {
        BannerModel model = BannerModel.CHARACTER;
        int pulls = 150;
        int fiveStars = 2;
        int completed = 120;
        Random random = new Random(42);
        int players = 200_000;
        double luckier = 0;
        for (int p = 0; p < players; p++) {
            int count = 0;
            int lastFiveStar = 0;
            int pity = 0;
            for (int n = 1; n <= pulls; n++) {
                pity++;
                if (random.nextDouble() < model.rate(pity)) {
                    count++;
                    lastFiveStar = n;
                    pity = 0;
                }
            }
            if (count > fiveStars || count == fiveStars && lastFiveStar < completed) {
                luckier += 1;
            } else if (count == fiveStars && lastFiveStar == completed) {
                luckier += 0.5;
            }
        }
        assertThat(pityTopPercent(model, fiveStars, completed, pulls)).isCloseTo(luckier / players * 100, within(0.3));
    }

    @Test
    void percentilesOfSimulatedPlayersAreUniform() {
        // 모델대로 뽑은 가상 유저라면 퍼센타일이 0~100에 고르게 퍼져야 한다 (편향 검사)
        BannerModel model = BannerModel.LIGHT_CONE;
        Random random = new Random(7);
        int players = 1_500;
        double[] percentiles = new double[players];
        for (int p = 0; p < players; p++) {
            int pulls = 50 + random.nextInt(551);
            int count = 0;
            int completed = 0;
            int pity = 0;
            for (int n = 1; n <= pulls; n++) {
                pity++;
                if (random.nextDouble() < model.rate(pity)) {
                    count++;
                    completed = n;
                    pity = 0;
                }
            }
            percentiles[p] = pityTopPercent(model, count, completed, pulls) / 100;
        }
        assertThat(Arrays.stream(percentiles).average().orElseThrow()).isCloseTo(0.5, within(0.025));
        assertThat(ksDistanceFromUniform(percentiles)).isLessThan(0.05);
    }

    static double ksDistanceFromUniform(double[] values) {
        double[] sorted = values.clone();
        Arrays.sort(sorted);
        double distance = 0;
        for (int i = 0; i < sorted.length; i++) {
            distance = Math.max(distance, Math.max((i + 1.0) / sorted.length - sorted[i], sorted[i] - (double) i / sorted.length));
        }
        return distance;
    }

    @Test
    void truncatingAboveTotalKeepsResultExact() {
        double[] pmf = pityDistribution(BannerModel.CHARACTER);
        double[] full = sumOf(pmf, 5, Integer.MAX_VALUE);
        double[] truncated = sumOf(pmf, 5, 280);
        assertThat(truncated).hasSize(281);
        for (int s = 0; s <= 280; s++) {
            assertThat(truncated[s]).isCloseTo(full[s], within(1e-15));
        }
    }

    @Test
    void combinesPercentilesAsWeightedZScores() {
        assertThat(combinedTopPercent(List.of(new WeightedPercentile(23.4, 10)))).isCloseTo(23.4, within(1e-4));
        assertThat(combinedTopPercent(List.of(new WeightedPercentile(50, 3), new WeightedPercentile(50, 9)))).isCloseTo(50, within(1e-4));
        // 두 배너 모두 상위 10%면 근거가 쌓여서 종합은 더 극단적이다
        assertThat(combinedTopPercent(List.of(new WeightedPercentile(10, 1), new WeightedPercentile(10, 1)))).isLessThan(5.0);
        // 데이터가 많은 배너 쪽으로 기운다
        assertThat(combinedTopPercent(List.of(new WeightedPercentile(10, 10), new WeightedPercentile(90, 1)))).isLessThan(20.0);
    }

    @Test
    void normalHelpersAreInverse() {
        for (double x : new double[] {-3.5, -1.2, 0, 0.7, 2.9}) {
            assertThat(normalQuantile(normalCdf(x))).isCloseTo(x, within(1e-5));
        }
        assertThat(normalCdf(1.959964)).isCloseTo(0.975, within(1e-6));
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
