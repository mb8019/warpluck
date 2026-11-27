package io.github.mb8019.warpluck.plan;

import java.util.List;

/**
 * 뽑기 계획 계산 결과: 지금 상태에서 pulls번 더 뽑으면 원하는 픽업을 copies개 이상 얻을 확률.
 *
 * @param pity               마지막 최고 등급 이후 지금까지 뽑은 횟수
 * @param guaranteed         다음 최고 등급이 원하는 픽업으로 확정인지
 * @param chance             pulls번 안에 얻을 확률 (0~1)
 * @param expectedPulls      얻을 때까지 평균 횟수
 * @param worstPulls         아무리 운이 나빠도 이 횟수 안에는 얻는다
 * @param needed             확률별로 필요한 횟수 (50%, 75%, 90%, 99%)
 * @param curve              그래프용: 횟수별 누적 확률
 * @param wantedRate         확정이 아닐 때 최고 등급이 원하는 픽업일 확률
 * @param guaranteeAfterMiss 한 번 놓치면 다음은 확정인지 (명조 무기처럼 늘 픽업이면 false)
 * @param banners            이 게임에서 계산할 수 있는 배너
 */
public record PullPlan(
        String game,
        String banner,
        String label,
        int pity,
        boolean guaranteed,
        int copies,
        int pulls,
        double chance,
        double expectedPulls,
        int worstPulls,
        List<Needed> needed,
        List<Point> curve,
        int hardPity,
        int softPityStart,
        double wantedRate,
        boolean guaranteeAfterMiss,
        List<Option> banners) {

    /** 확률 chance가 되려면 pulls번 */
    public record Needed(double chance, int pulls) {
    }

    /** pulls번 안에 얻을 확률 */
    public record Point(int pulls, double chance) {
    }

    /**
     * 고를 수 있는 배너
     *
     * @param maxCopies 목표로 고를 수 있는 최대 개수 (캐릭터 7 = 명함+돌파 6, 무기 5 = 재련 5)
     * @param maxPity   넣을 수 있는 지금 스택의 최댓값 (천장 - 1)
     */
    public record Option(String key, String label, boolean weapon, int maxCopies, int maxPity, double wantedRate, boolean guaranteeAfterMiss) {
    }
}
