package io.github.mb8019.warpluck.analysis;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.github.mb8019.warpluck.TestFixtures;
import io.github.mb8019.warpluck.luck.BannerModel;
import io.github.mb8019.warpluck.luck.LuckCalculator;
import io.github.mb8019.warpluck.luck.LuckCalculator.WeightedPercentile;
import io.github.mb8019.warpluck.warp.GachaPool;
import io.github.mb8019.warpluck.warp.WarpRecord;
import io.github.mb8019.warpluck.warp.WarpSimulator;

class AnalysisServiceTest {

    private final AnalysisService service = new AnalysisService(new PityAnalyzer(TestFixtures.properties()));

    @Test
    void reportsEveryPoolAndCombinesScoredOnes() {
        Map<GachaPool, List<WarpRecord>> simulated = new WarpSimulator(TestFixtures.properties()).simulate(1L);

        AnalysisReport report = service.analyze(simulated, true);

        assertThat(report.pools()).extracting(PoolReport::pool).containsExactly(GachaPool.values());
        int scoredFiveStars = report.pools().stream()
                .filter(pool -> pool.luck() != null)
                .mapToInt(pool -> pool.luck().fiveStarCount())
                .sum();
        assertThat(report.overall().fiveStarCount()).isEqualTo(scoredFiveStars);
        assertThat(report.overall().topPercent()).isBetween(0.0, 100.0);
        assertThat(report.summary().pools()).extracting(LuckSummary.PoolSummary::banner)
                .doesNotContain(GachaPool.DEPARTURE.label());
        assertThat(report.uid()).isEqualTo("80****001");
    }

    @Test
    void overallPercentileOfSimulatedPlayersIsNotBiased() {
        WarpSimulator simulator = new WarpSimulator(TestFixtures.properties());
        double sum = 0;
        int players = 300;
        for (long seed = 0; seed < players; seed++) {
            sum += service.analyze(simulator.simulate(seed), true).overall().topPercent();
        }
        // 고르게 퍼져 있다면 평균이 50 근처 (표준오차 약 1.7)
        assertThat(sum / players).isBetween(45.0, 55.0);
    }

    @Test
    void overallCombinesUnroundedPercentiles() {
        // 2회, 2회 만에 5성 두 개: 반올림하면 0.0%가 되는 극단값
        List<WarpRecord> character = List.of(
                TestFixtures.pull(1, "11", "20000", 3), TestFixtures.pull(2, "11", "1302", 5),
                TestFixtures.pull(3, "11", "20000", 3), TestFixtures.pull(4, "11", "1302", 5));
        List<WarpRecord> standard = new ArrayList<>();
        for (int i = 1; i < 62; i++) {
            standard.add(TestFixtures.pull(100 + i, "1", "20000", 3));
        }
        standard.add(TestFixtures.pull(162, "1", "1003", 5));
        double characterRaw = LuckCalculator.pityTopPercent(BannerModel.CHARACTER, 2, 4, 4);
        double standardRaw = LuckCalculator.pityTopPercent(BannerModel.CHARACTER, 1, 62, 62);
        assertThat(characterRaw).isLessThan(0.05);

        AnalysisReport report = service.analyze(
                Map.of(GachaPool.CHARACTER_EVENT, character, GachaPool.STANDARD, standard), true);

        double expected = LuckCalculator.combinedTopPercent(List.of(
                new WeightedPercentile(characterRaw, Math.sqrt(4)), new WeightedPercentile(standardRaw, Math.sqrt(62))));
        assertThat(report.overall().topPercent()).isEqualTo(Math.round(expected * 10) / 10.0);
    }

    @Test
    void groupsByGachaTypeAndIgnoresUnknownBanners() {
        List<WarpRecord> records = List.of(
                TestFixtures.pull(1, "11", "20000", 3),
                TestFixtures.pull(2, "12", "20000", 3),
                TestFixtures.pull(3, "21", "20000", 3));

        Map<GachaPool, List<WarpRecord>> grouped = AnalysisService.groupByPool(records);

        assertThat(grouped).containsOnlyKeys(GachaPool.CHARACTER_EVENT, GachaPool.LIGHT_CONE_EVENT);
    }

    @Test
    void masksUid() {
        assertThat(AnalysisService.maskUid("812345678")).isEqualTo("81****678");
        assertThat(AnalysisService.maskUid("1234")).isEqualTo("****");
    }
}
