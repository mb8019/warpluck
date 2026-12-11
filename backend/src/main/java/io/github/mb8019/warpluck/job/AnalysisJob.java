package io.github.mb8019.warpluck.job;

import java.util.List;

import io.github.mb8019.warpluck.analysis.AnalysisReport;
import io.github.mb8019.warpluck.gacha.FetchProgress;
import io.github.mb8019.warpluck.game.Game;
import io.github.mb8019.warpluck.store.LinkedPlayer;

/**
 * URL로 기록을 불러와 분석하는 작업 하나. id를 아는 사람(요청한 사람)만 결과를 보고 저장·삭제할 수 있다.
 * 받아온 기록은 authkey로 호요버스가 직접 준 것이라, 이 작업을 통해서만 UID에 저장할 수 있다.
 */
final class AnalysisJob {

    final String id;
    final Game game;
    final boolean fullHistory;

    volatile JobStatus status = JobStatus.RUNNING;
    volatile FetchProgress progress;
    volatile AnalysisReport report;
    volatile JobView.JobError error;
    volatile String uid;
    volatile JobView.Saved saved;
    /** 배너당 최대 페이지 수에 걸려 오래된 기록을 다 받지 못했는지 (그러면 "첫 뽑기부터 있음"으로 저장하지 않는다) */
    volatile boolean truncated;
    /** 이미 저장한 기록에 닿아서 새 기록만 받았는지 (그러면 받은 기록만으로 처음부터 다시 저장할 수 없다) */
    volatile boolean reachedSaved;

    AnalysisJob(String id, Game game, boolean fullHistory) {
        this.id = id;
        this.game = game;
        this.fullHistory = fullHistory;
    }

    /** 캐시 무게: 작업 자체(10) + 결과의 기록 목록 건수 */
    int weight() {
        AnalysisReport current = report;
        int history = current == null ? 0 : current.pools().stream().mapToInt(pool -> pool.history().size()).sum();
        return 10 + history;
    }

    /** @param recordsHeld 저장에 쓸 기록을 아직 들고 있는지 */
    JobView view(boolean recordsHeld, List<LinkedPlayer> linked) {
        return new JobView(id, game.slug(), status, progress, report, error, saved,
                status == JobStatus.DONE && uid != null && recordsHeld, linked, null);
    }
}
