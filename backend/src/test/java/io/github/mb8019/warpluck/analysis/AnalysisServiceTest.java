package io.github.mb8019.warpluck.analysis;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.github.mb8019.warpluck.TestFixtures;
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
