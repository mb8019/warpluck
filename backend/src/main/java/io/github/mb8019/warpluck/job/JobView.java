package io.github.mb8019.warpluck.job;

import java.time.Instant;

import io.github.mb8019.warpluck.analysis.AnalysisReport;
import io.github.mb8019.warpluck.gacha.FetchProgress;

/**
 * @param progress 진행 중일 때의 상태
 * @param report   끝났을 때의 결과
 * @param error    실패했을 때 사용자에게 보여줄 문구
 * @param saved    UID로 저장돼 있으면 그 정보 (저장된 기록과 합쳐서 분석했다면 그 기록 수 포함)
 * @param savable  저장·삭제할 수 있는지 (UID가 있는 기록을 받아왔을 때)
 */
public record JobView(
        String id,
        String game,
        JobStatus status,
        FetchProgress progress,
        AnalysisReport report,
        JobError error,
        Saved saved,
        boolean savable) {

    public record JobError(int status, String detail) {
    }

    /**
     * @param storedRecords 저장소에 있는 전체 기록 수
     * @param addedRecords  이번에 새로 추가된 기록 수
     */
    public record Saved(Instant updatedAt, int storedRecords, int addedRecords) {
    }
}
