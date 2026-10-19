package io.github.mb8019.warpluck.analysis;

/**
 * 워프 기록 화면에 보여줄 최고 등급·그 아래 등급(5성·4성 / S급·A급) 기록 한 건.
 *
 * @param pity      같은 등급 이상이 마지막으로 나온 뒤 몇 번째 뽑기에서 나왔는지 (최고 등급은 운 분석의 천장 횟수와 같다)
 * @param pityExact false면 기록 시작 전이나 끊긴 곳 앞의 횟수를 몰라서 실제로는 더 많을 수 있음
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
}
