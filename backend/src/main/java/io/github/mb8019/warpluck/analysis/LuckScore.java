package io.github.mb8019.warpluck.analysis;

import com.fasterxml.jackson.annotation.JsonIgnore;

/**
 * @param fiveStarCount       계산에 포함된 5성 개수
 * @param completedPulls      그 5성들을 얻는 데 쓴 횟수
 * @param pulls               계산에 쓴 전체 횟수 (마지막 5성 이후 진행 중인 횟수 포함)
 * @param averagePity         5성 평균 획득 횟수 (5성이 없으면 null)
 * @param expectedAveragePity 확률 모델상 기대 평균
 * @param topPercent          상위 몇 % (작을수록 운이 좋음, 화면용으로 0.1~99.9로 자르고 반올림)
 * @param rawTopPercent       자르거나 반올림하기 전 값. 종합할 때 다시 계산하지 않고 쓴다 (응답에는 넣지 않는다)
 */
public record LuckScore(
        int fiveStarCount,
        int completedPulls,
        int pulls,
        Double averagePity,
        double expectedAveragePity,
        double topPercent,
        @JsonIgnore double rawTopPercent) {
}
