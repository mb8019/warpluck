package io.github.mb8019.warpluck.luck;

import static io.github.mb8019.warpluck.luck.LuckCalculator.*;
import io.github.mb8019.warpluck.luck.LuckCalculator.Score;
import io.github.mb8019.warpluck.luck.LuckCalculator.WeightedScore;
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
        java.util.Map<String, Double> official = java.util.Map.ofEntries(
                java.util.Map.entry("genshin/CHARACTER_EVENT", 0.016), java.util.Map.entry("genshin/WEAPON_EVENT", 0.0185),
                java.util.Map.entry("genshin/STANDARD", 0.016),
                java.util.Map.entry("starrail/CHARACTER_EVENT", 0.016), java.util.Map.entry("starrail/LIGHT_CONE_EVENT", 0.0187),
                java.util.Map.entry("starrail/STANDARD", 0.016),
                java.util.Map.entry("starrail/COLLAB_CHARACTER", 0.016), java.util.Map.entry("starrail/COLLAB_LIGHT_CONE", 0.0187),
                java.util.Map.entry("zzz/AGENT_EVENT", 0.016), java.util.Map.entry("zzz/W_ENGINE_EVENT", 0.02),
                java.util.Map.entry("zzz/STANDARD", 0.016), java.util.Map.entry("zzz/BANGBOO", 0.02),
                java.util.Map.entry("zzz/AGENT_RESCREENING", 0.016), java.util.Map.entry("zzz/W_ENGINE_REVERBERATION", 0.02));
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
    void wuwaUsesFlatRateWithoutSoftPity() {
        // 명조는 소프트 천장을 두지 않기로 했다: 80회 전까지 0.8%로 같고 80회째 확정.
        // 평균 = (1 - 0.992^80) / 0.008 = 59.26회 (종합 1.69%, 공지된 종합 확률 1.8%보다 낮다)
        io.github.mb8019.warpluck.game.BannerType character = io.github.mb8019.warpluck.game.Game.WUTHERING_WAVES.banners().getFirst();
        double expected = (1 - Math.pow(0.992, 80)) / 0.008;
        assertThat(expectedValue(pityDistribution(character.model()))).isCloseTo(expected, within(1e-9));
        assertThat(character.model().rate(79)).isEqualTo(0.008);
        assertThat(character.model().rate(80)).isEqualTo(1.0);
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
    void combinesScoresAsWeightedZScores() {
        Score median = new Score(0.0, null);
        Score top10 = new Score(LuckCalculator.normalQuantile(0.1), null);
        assertThat(combinedTopPercent(List.of(new WeightedScore(new Score(LuckCalculator.normalQuantile(0.234), null), 10))))
                .isCloseTo(23.4, within(0.2));
        assertThat(combinedTopPercent(List.of(new WeightedScore(median, 3), new WeightedScore(median, 9)))).isCloseTo(50, within(0.2));
        // 두 배너 모두 상위 10%면 근거가 쌓여서 종합은 더 극단적이다
        assertThat(combinedTopPercent(List.of(new WeightedScore(top10, 1), new WeightedScore(top10, 1)))).isLessThan(5.0);
        // 데이터가 많은 배너 쪽으로 기운다
        assertThat(combinedTopPercent(List.of(new WeightedScore(top10, 10),
                new WeightedScore(new Score(LuckCalculator.normalQuantile(0.9), null), 1)))).isLessThan(20.0);
    }

    @Test
    void combinesDiscreteScoresByTheirExactDistribution() {
        // 결과가 두 가지뿐인 배너 두 개: 합친 점수는 -2, 0, 2가 1/4, 1/2, 1/4
        LuckCalculator.ScoreDistribution coin = new LuckCalculator.ScoreDistribution(new double[] {-1, 1}, new double[] {0.5, 0.5});
        assertThat(combinedTopPercent(List.of(new WeightedScore(new Score(-1, coin), 1), new WeightedScore(new Score(-1, coin), 1))))
                .isCloseTo(12.5, within(1e-6));
        assertThat(combinedTopPercent(List.of(new WeightedScore(new Score(-1, coin), 1), new WeightedScore(new Score(1, coin), 1))))
                .isCloseTo(50.0, within(1e-6));
    }

    @Test
    void scoreDistributionMatchesTheObservedScore() {
        // 결과를 나열한 분포 안에 실제 결과의 점수가 그대로 들어 있어야 합칠 때 같은 칸에 들어간다
        LuckCalculator.Rank rank = LuckCalculator.pityRank(BannerModel.CHARACTER, 1, 40, 70);
        Score score = LuckCalculator.bannerScore(BannerModel.CHARACTER, rank, 70);
        assertThat(java.util.Arrays.stream(score.distribution().z()).map(z -> Math.abs(z - score.z())).min().orElseThrow())
                .isLessThan(1e-9);
        assertThat(java.util.Arrays.stream(score.distribution().p()).sum()).isCloseTo(1.0, within(1e-9));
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

    @Test
    void coinPercentileMatchesBinomialDpAndIsFastForLargeCounts() {
        for (double rate : new double[] {0.5, 0.55, 0.75}) {
            for (int played : new int[] {1, 7, 40}) {
                for (int wins = 0; wins <= played; wins++) {
                    assertThat(coinTopPercent(played, wins, rate)).isCloseTo(binomialDp(played, wins, rate), within(1e-9));
                }
            }
        }
        assertThat(coinTopPercent(3, 3, 1.0)).isEqualTo(50.0);
        assertThat(coinTopPercent(3, 2, 1.0)).isEqualTo(100.0);
        long start = System.nanoTime();
        assertThat(coinTopPercent(20_000, 10_000, 0.5)).isCloseTo(50.0, within(0.5));
        assertThat((System.nanoTime() - start) / 1e9).isLessThan(0.5);
    }

    @Test
    void impossibleCountsFinishQuickly() {
        long start = System.nanoTime();
        assertThat(pityTopPercent(BannerModel.CHARACTER, 20_000, 20_000, 20_000)).isLessThan(1e-6);
        assertThat((System.nanoTime() - start) / 1e9).isLessThan(5.0);
    }

    @Test
    void fftConvolutionMatchesDirectConvolution() {
        double[] a = new double[3000];
        double[] b = new double[2500];
        java.util.Random random = new java.util.Random(7);
        for (int i = 0; i < a.length; i++) {
            a[i] = random.nextDouble() < 0.3 ? random.nextDouble() : 0.0;
        }
        for (int i = 0; i < b.length; i++) {
            b[i] = random.nextDouble();
        }
        double[] direct = LuckCalculator.convolve(a, b, Integer.MAX_VALUE);
        double[] fft = LuckCalculator.convolveFft(a, b);
        assertThat(fft).hasSize(direct.length);
        for (int i = 0; i < direct.length; i++) {
            assertThat(fft[i]).isCloseTo(direct[i], within(1e-9 * (1 + Math.abs(direct[i]))));
        }
    }

    private static double binomialDp(int played, int wins, double rate) {
        double[] dist = {1.0};
        for (int i = 0; i < played; i++) {
            double[] next = new double[dist.length + 1];
            for (int w = 0; w < dist.length; w++) {
                next[w] += dist[w] * (1.0 - rate);
                next[w + 1] += dist[w] * rate;
            }
            dist = next;
        }
        double more = 0.0;
        for (int w = wins + 1; w < dist.length; w++) {
            more += dist[w];
        }
        return (more + 0.5 * dist[wins]) * 100.0;
    }
}
