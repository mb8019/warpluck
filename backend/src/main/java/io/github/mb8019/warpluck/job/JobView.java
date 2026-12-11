package io.github.mb8019.warpluck.job;

import java.time.Instant;
import java.util.List;

import io.github.mb8019.warpluck.analysis.AnalysisReport;
import io.github.mb8019.warpluck.gacha.FetchProgress;
import io.github.mb8019.warpluck.store.LinkedPlayer;
import io.github.mb8019.warpluck.store.PlayerListing;

/**
 * @param progress 진행 중일 때의 상태
 * @param report   끝났을 때의 결과
 * @param error    실패했을 때 사용자에게 보여줄 문구
 * @param saved    UID로 저장돼 있으면 그 정보 (저장된 기록과 합쳐서 분석했다면 그 기록 수 포함)
 * @param savable  저장·삭제할 수 있는지 (UID가 있는 기록을 받아왔을 때)
 * @param linked   저장된 계정이 다른 게임 계정과 묶여 있으면 그 계정들 (세 게임 한 번에 불러와 연결했을 때)
 * @param mine     로그인한 사람의 계정에 이 UID가 들어 있는지. 로그인하지 않았거나 저장하지 않은 결과면 null
 */
public record JobView(
        String id,
        String game,
        JobStatus status,
        FetchProgress progress,
        AnalysisReport report,
        JobError error,
        Saved saved,
        boolean savable,
        List<LinkedPlayer> linked,
        Boolean mine) {

    public JobView withMine(Boolean mine) {
        return new JobView(id, game, status, progress, report, error, saved, savable, linked, mine);
    }

    public record JobError(int status, String detail) {
    }

    /**
     * @param storedRecords 저장소에 있는 전체 기록 수
     * @param addedRecords  이번에 새로 추가된 기록 수
     * @param listed        운 비교 목록에 올렸는지
     * @param memo          목록에서 UID 아래에 보여 줄 메모 (없으면 null)
     */
    public record Saved(Instant updatedAt, int storedRecords, int addedRecords, boolean listed, String memo) {

        Saved with(PlayerListing listing) {
            return new Saved(updatedAt, storedRecords, addedRecords, listing.listed(), listing.memo());
        }
    }
}
