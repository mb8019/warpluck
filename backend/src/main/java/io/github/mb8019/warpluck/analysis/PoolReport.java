package io.github.mb8019.warpluck.analysis;

import java.util.List;

import io.github.mb8019.warpluck.warp.GachaPool;

/**
 * @param currentPity      마지막 5성 이후 진행 중인 횟수
 * @param currentPityExact false면 기록 시작 전 횟수를 몰라서 실제로는 더 많을 수 있음
 * @param guaranteed       다음 5성이 픽업 확정인지 (null = 모름 또는 픽업 없는 배너)
 * @param excludedPulls    시작 천장 횟수를 몰라서 운 계산에서 뺀 첫 구간의 횟수
 * @param luck             완료된 5성이 없거나 운 계산 대상이 아니면 null
 * @param fiftyFifty       픽업 판정이 한 번도 없으면 null
 */
public record PoolReport(
        GachaPool pool,
        String label,
        int totalPulls,
        int fourStarCount,
        List<FiveStarPull> fiveStars,
        int hardPity,
        int currentPity,
        boolean currentPityExact,
        Boolean guaranteed,
        int excludedPulls,
        LuckScore luck,
        FiftyFifty fiftyFifty) {
}
