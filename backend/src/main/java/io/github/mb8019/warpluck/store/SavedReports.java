package io.github.mb8019.warpluck.store;

import java.time.Duration;
import java.time.Instant;

import org.springframework.stereotype.Component;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import io.github.mb8019.warpluck.analysis.AnalysisReport;
import io.github.mb8019.warpluck.analysis.AnalysisService;
import io.github.mb8019.warpluck.game.Game;

/**
 * UID로 저장한 기록의 분석 결과. 기록이 많은 계정은 저장된 기록을 모두 읽어 다시 계산하는 데 수십~수백 ms가 걸려서,
 * 같은 계정을 다시 볼 때는 계산해 둔 결과를 쓴다. 저장·추가·삭제하면 마지막 업데이트 시각과 기록 수가 바뀌어 새로 계산한다.
 */
@Component
public class SavedReports {

    /** 캐시 무게 상한: 결과 하나는 10 + 기록 목록(history) 건수 (작업 캐시와 같은 기준, 기록 목록 한 건은 약 200바이트) */
    static final long MAX_WEIGHT = 100_000;

    private record Key(Game game, String uid, Instant updatedAt, int recordCount, boolean fullHistory) {
    }

    private final Cache<Key, AnalysisReport> reports = Caffeine.newBuilder()
            .expireAfterAccess(Duration.ofMinutes(30))
            .maximumWeight(MAX_WEIGHT)
            .weigher((Key key, AnalysisReport report) -> 10 + report.pools().stream().mapToInt(pool -> pool.history().size()).sum())
            .build();

    private final GachaRecordStore store;
    private final AnalysisService analysisService;

    public SavedReports(GachaRecordStore store, AnalysisService analysisService) {
        this.store = store;
        this.analysisService = analysisService;
    }

    public AnalysisReport report(StoredPlayer player) {
        Key key = new Key(player.game(), player.uid(), player.updatedAt(), player.recordCount(), player.fullHistory());
        return reports.get(key, ignored -> {
            StoredHistory history = store.load(player.game(), player.uid());
            return analysisService.analyze(player.game(), history.records(), player.fullHistory(), history.gapIds());
        });
    }
}
