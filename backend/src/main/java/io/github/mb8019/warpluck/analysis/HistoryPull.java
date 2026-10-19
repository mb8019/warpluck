package io.github.mb8019.warpluck.analysis;

/**
 * 워프 기록 화면에 보여줄 최고 등급·그 아래 등급(5성·4성 / S급·A급) 기록 한 건.
 *
 * @param pity      최고 등급은 직전 최고 등급 이후, 그 아래 등급은 직전 같은 등급 이후 몇 번째 뽑기인지
 *                  (최고 등급은 운 분석의 천장 횟수와 같고, 4성 횟수는 사이에 나온 5성도 센다)
 * @param pityExact false면 기록 시작 전 횟수를 모르거나 사이에 빠진 기록이 있어서 정확한 횟수가 아님
 * @param outcome   최고 등급의 픽업 판정 (그 아래 등급은 null)
 */
public record HistoryPull(
        String name,
        String itemId,
        String itemType,
        int rank,
        String time,
        int pity,
        boolean pityExact,
        Outcome outcome) {

    HistoryPull withPityExact(boolean exact) {
        return new HistoryPull(name, itemId, itemType, rank, time, pity, exact, outcome);
    }
}
