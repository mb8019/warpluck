package io.github.mb8019.warpluck.luck;

/**
 * 배너 한 종류의 5성 확률 구조.
 *
 * <p>기본 확률·천장·픽업 확률은 게임 내 공지 기준이고, 소프트 천장 구간(시작 지점과 증가폭)은
 * 커뮤니티 통계로 추정된 값이다. 이 값으로 계산한 평균 획득 횟수가 공지된 "종합 확률"
 * (캐릭터 1.6%, 광추 1.87%)과 일치하는지는 테스트로 검증한다.
 *
 * @param baseRate      소프트 천장 전 5성 확률
 * @param softPityStart 확률이 오르기 시작하는 뽑기 순번 (직전 5성 이후 1부터 셈)
 * @param softPityStep  소프트 천장 구간에서 한 번마다 오르는 확률
 * @param hardPity      5성이 확정되는 순번
 * @param featuredRate  5성이 나왔을 때 픽업 대상일 확률 (확정 상태가 아닐 때)
 * @param halfPity      이 순번 한 번만 확률이 halfPityRate로 오른다 (블루 아카이브 모집 스택 100). 없으면 0
 * @param halfPityRate  halfPity 순번의 확률
 */
public record BannerModel(
        double baseRate,
        int softPityStart,
        double softPityStep,
        int hardPity,
        double featuredRate,
        int halfPity,
        double halfPityRate) {

    public BannerModel(double baseRate, int softPityStart, double softPityStep, int hardPity, double featuredRate) {
        this(baseRate, softPityStart, softPityStep, hardPity, featuredRate, 0, 0.0);
    }

    /** 캐릭터 이벤트 워프 / 정규 워프 */
    public static final BannerModel CHARACTER = new BannerModel(0.006, 74, 0.06, 90, 0.5);

    /** 광추 이벤트 워프 */
    public static final BannerModel LIGHT_CONE = new BannerModel(0.008, 66, 0.07, 80, 0.75);

    /** 초행길 워프: 50회 안에 5성 캐릭터 확정 (소프트 천장 구간에 닿기 전에 끝남) */
    public static final BannerModel DEPARTURE = new BannerModel(0.006, 74, 0.06, 50, 1.0);

    /** 직전 5성 이후 n번째 뽑기(1부터)에서 5성이 나올 확률 */
    public double rate(int n) {
        if (n >= hardPity) {
            return 1.0;
        }
        if (n == halfPity) {
            return Math.max(baseRate, halfPityRate);
        }
        if (n < softPityStart) {
            return baseRate;
        }
        return Math.min(1.0, baseRate + softPityStep * (n - softPityStart + 1));
    }
}
