package io.github.mb8019.warpluck.job;

import java.util.List;

import io.github.mb8019.warpluck.analysis.AnalysisReport;
import io.github.mb8019.warpluck.gacha.FetchProgress;
import io.github.mb8019.warpluck.gacha.GachaRecord;
import io.github.mb8019.warpluck.game.Game;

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
    /** 분석에 쓴 기록 (저장할 때 다시 받지 않도록 잠시 들고 있는다) */
    volatile List<GachaRecord> records = List.of();
    volatile String uid;
    volatile JobView.Saved saved;

    AnalysisJob(String id, Game game, boolean fullHistory) {
        this.id = id;
        this.game = game;
        this.fullHistory = fullHistory;
    }

    JobView view() {
        return new JobView(id, game.slug(), status, progress, report, error, saved, status == JobStatus.DONE && uid != null);
    }
}
