package io.github.mb8019.warpluck.analysis;

import java.util.List;

/**
 * @param banner           배너 묶음 키 (예: CHARACTER_EVENT)
 * @param fourStarCount    그 아래 등급(4성 / A급) 개수
 * @param fiveStars        최고 등급(5성 / S급) 기록
 * @param currentPity      마지막 5성 이후 진행 중인 횟수
 * @param currentPityExact false면 기록 시작 전 횟수를 몰라서 실제로는 더 많을 수 있음
 * @param guaranteed       다음 5성이 픽업 확정인지 (null = 모름 또는 픽업 없는 배너)
 * @param excludedPulls    시작 천장 횟수를 몰라서 운 계산에서 뺀 구간(기록 첫 구간, 끊긴 곳에 걸친 구간)의 횟수
 * @param gaps             저장된 기록과 새 기록 사이가 끊겨서 기록이 빠졌을 수 있는 곳의 수
 * @param history          최고 등급과 그 아래 등급 기록 (시간순). 가장 낮은 등급은 개수만 totalPulls에서 셈한다
 * @param luck             완료된 5성이 없거나 운 계산 대상이 아니면 null
 * @param fiftyFifty       픽업 판정이 한 번도 없으면 null
 */
public record PoolReport(
        String banner,
        String label,
        int totalPulls,
        int fourStarCount,
        List<FiveStarPull> fiveStars,
        int hardPity,
        int currentPity,
        boolean currentPityExact,
        Boolean guaranteed,
        int excludedPulls,
        int gaps,
        List<HistoryPull> history,
        LuckScore luck,
        FiftyFifty fiftyFifty) {
}
