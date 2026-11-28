package io.github.mb8019.warpluck.api;

import java.time.Instant;
import java.util.List;

import io.github.mb8019.warpluck.analysis.LuckScore;

/**
 * 계정들의 운을 나란히 본 결과.
 *
 * @param players 목록에서 고른 계정 (청한 순서대로. 그사이 목록에서 내렸거나 지운 계정은 빠진다)
 */
public record CompareView(List<Player> players) {

    /**
     * @param key         목록에서 그 계정을 가리키는 이름
     * @param uid         가린 UID
     * @param memo        저장한 사람이 적은 메모 (없으면 null)
     * @param recordCount 분석한 기록 수
     * @param fullHistory 첫 뽑기부터 기록이 다 있는지
     * @param overall     종합 운 (계산할 기록이 없으면 null)
     * @param duels       픽업 승부 전적을 모든 배너에서 더한 것 (한 번도 없으면 null)
     */
    public record Player(String key, String uid, String memo, Instant updatedAt, int recordCount, boolean fullHistory, LuckScore overall,
            Duels duels, List<Pool> pools) {
    }

    public record Duels(int played, int won) {
    }

    /** @param topPercent 그 배너의 운 (계산할 기록이 없으면 null) */
    public record Pool(String banner, String label, int totalPulls, int topCount, Double topPercent) {
    }
}
