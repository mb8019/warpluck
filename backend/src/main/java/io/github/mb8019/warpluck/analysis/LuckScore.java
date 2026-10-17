package io.github.mb8019.warpluck.analysis;

/**
 * @param fiveStarCount       계산에 포함된 5성 개수
 * @param completedPulls      그 5성들을 얻는 데 쓴 횟수
 * @param pulls               계산에 쓴 전체 횟수 (마지막 5성 이후 진행 중인 횟수 포함)
 * @param averagePity         5성 평균 획득 횟수 (5성이 없으면 null)
 * @param expectedAveragePity 확률 모델상 기대 평균
 * @param topPercent          상위 몇 % (작을수록 운이 좋음)
 */
public record LuckScore(
        int fiveStarCount,
        int completedPulls,
        int pulls,
        Double averagePity,
        double expectedAveragePity,
        double topPercent) {
}
