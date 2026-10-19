package io.github.mb8019.warpluck.analysis;

/**
 * @param pity    직전 5성 이후 몇 번째 뽑기에서 나왔는지
 * @param counted 운 계산에서 빠지지 않았는지 (기록 첫 구간은 시작 천장 횟수를 몰라서 뺄 수 있음, 운 계산 대상이 아닌 배너는 항상 true)
 */
public record FiveStarPull(
        String name,
        String itemId,
        String time,
        int pity,
        Outcome outcome,
        boolean counted) {
}
