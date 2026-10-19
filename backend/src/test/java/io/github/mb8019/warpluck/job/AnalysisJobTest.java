package io.github.mb8019.warpluck.job;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import io.github.mb8019.warpluck.TestFixtures;
import io.github.mb8019.warpluck.analysis.AnalysisReport;
import io.github.mb8019.warpluck.analysis.AnalysisService;
import io.github.mb8019.warpluck.analysis.PityAnalyzer;
import io.github.mb8019.warpluck.gacha.GachaSimulator;
import io.github.mb8019.warpluck.game.Game;

class AnalysisJobTest {

    @Test
    void weightGrowsWithTheHistoryInTheReport() {
        AnalysisJob job = new AnalysisJob("id", Game.STAR_RAIL, false);
        assertThat(job.weight()).isEqualTo(10);

        AnalysisService service = new AnalysisService(new PityAnalyzer(TestFixtures.standardPool()));
        AnalysisReport report = service.analyze(Game.STAR_RAIL, new GachaSimulator(TestFixtures.standardPool()).simulate(Game.STAR_RAIL, 1L), true);
        job.report = report;

        int history = report.pools().stream().mapToInt(pool -> pool.history().size()).sum();
        assertThat(history).isPositive();
        assertThat(job.weight()).isEqualTo(10 + history);
    }
}
