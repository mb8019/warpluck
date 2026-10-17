package io.github.mb8019.warpluck.analysis;

/**
 * @param fiveStarCount       계산에 포함된 5성 개수
 * @param pulls               그 5성들을 얻는 데 쓴 횟수
 * @param averagePity         평균 획득 횟수
 * @param expectedAveragePity 확률 모델상 기대 평균
 * @param topPercent          상위 몇 % (작을수록 운이 좋음)
 */
public record LuckScore(
        int fiveStarCount,
        int pulls,
        double averagePity,
        double expectedAveragePity,
        double topPercent) {
}
