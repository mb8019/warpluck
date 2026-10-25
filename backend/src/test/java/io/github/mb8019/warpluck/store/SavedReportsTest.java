package io.github.mb8019.warpluck.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import io.github.mb8019.warpluck.TestFixtures;
import io.github.mb8019.warpluck.analysis.AnalysisReport;
import io.github.mb8019.warpluck.analysis.AnalysisService;
import io.github.mb8019.warpluck.analysis.PityAnalyzer;
import io.github.mb8019.warpluck.gacha.GachaRecord;
import io.github.mb8019.warpluck.game.Game;

class SavedReportsTest {

    private final GachaRecordStore store = mock(GachaRecordStore.class);
    private final SavedReports reports = new SavedReports(store, new AnalysisService(new PityAnalyzer(TestFixtures.standardPool())));

    private static List<GachaRecord> history(int pulls) {
        List<GachaRecord> records = new ArrayList<>();
        for (int i = 1; i <= pulls; i++) {
            records.add(TestFixtures.pull(i, "11", i % 40 == 0 ? TestFixtures.FEATURED_CHARACTER : "20000", i % 40 == 0 ? 5 : 3));
        }
        return records;
    }

    @Test
    void reusesTheReportUntilSavedRecordsChange() {
        Instant saved = Instant.parse("2026-10-20T00:00:00Z");
        when(store.load(Game.STAR_RAIL, "812345678")).thenReturn(new StoredHistory(history(120), Set.of()));
        StoredPlayer player = new StoredPlayer(Game.STAR_RAIL, "812345678", true, saved, 120, false);

        AnalysisReport first = reports.report(player);
        AnalysisReport again = reports.report(player);

        assertThat(again).isSameAs(first);
        assertThat(first.recordCount()).isEqualTo(120);
        verify(store, times(1)).load(Game.STAR_RAIL, "812345678");

        // 새 기록이 추가되면 업데이트 시각과 기록 수가 바뀌어 다시 계산한다
        when(store.load(Game.STAR_RAIL, "812345678")).thenReturn(new StoredHistory(history(160), Set.of()));
        AnalysisReport updated = reports.report(new StoredPlayer(Game.STAR_RAIL, "812345678", true, saved.plusSeconds(60), 160, false));

        assertThat(updated.recordCount()).isEqualTo(160);
        assertThat(updated.overall().fiveStarCount()).isEqualTo(4);
        verify(store, times(2)).load(Game.STAR_RAIL, "812345678");
    }

    @Test
    void keepsAccountsAndGamesApart() {
        Instant saved = Instant.parse("2026-10-20T00:00:00Z");
        when(store.load(Game.STAR_RAIL, "812345678")).thenReturn(new StoredHistory(history(80), Set.of()));
        when(store.load(Game.STAR_RAIL, "812345679")).thenReturn(new StoredHistory(history(40), Set.of()));

        AnalysisReport mine = reports.report(new StoredPlayer(Game.STAR_RAIL, "812345678", true, saved, 80, false));
        AnalysisReport other = reports.report(new StoredPlayer(Game.STAR_RAIL, "812345679", true, saved, 40, false));

        assertThat(mine.recordCount()).isEqualTo(80);
        assertThat(other.recordCount()).isEqualTo(40);
    }
}
