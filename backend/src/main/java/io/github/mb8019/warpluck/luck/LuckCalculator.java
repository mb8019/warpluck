package io.github.mb8019.warpluck.luck;

import java.util.List;

/**
 * 확률 모델로 "전체 유저 분포"를 정확히 계산해서 운 퍼센타일을 구한다.
 *
 * <p>퍼센타일 정의: 무작위 유저가 같은 결과를 나보다 더 적은 횟수로 얻을 확률(동점은 절반).
 * 값이 작을수록 운이 좋다. 예) 7.1 이면 "상위 7.1%".
 */
public final class LuckCalculator {

    private LuckCalculator() {
    }

    /** pmf[n] = 5성 하나를 정확히 n회 만에 얻을 확률 (n = 1..hardPity, pmf[0] = 0) */
    public static double[] pityDistribution(BannerModel model) {
        double[] pmf = new double[model.hardPity() + 1];
        double survive = 1.0;
        for (int n = 1; n <= model.hardPity(); n++) {
            double rate = model.rate(n);
            pmf[n] = survive * rate;
            survive *= 1.0 - rate;
        }
        return pmf;
    }

    /** 픽업 5성 하나를 얻는 데 걸리는 횟수 분포: featuredRate 확률로 T, 아니면 픽뚫 후 확정이라 T + T' */
    public static double[] featuredDistribution(BannerModel model) {
        double[] pity = pityDistribution(model);
        double[] twice = convolve(pity, pity, Integer.MAX_VALUE);
        double[] pmf = new double[twice.length];
        for (int i = 0; i < twice.length; i++) {
            double once = i < pity.length ? pity[i] : 0.0;
            pmf[i] = model.featuredRate() * once + (1.0 - model.featuredRate()) * twice[i];
        }
        return pmf;
    }

    public static double expectedValue(double[] pmf) {
        double sum = 0.0;
        for (int n = 0; n < pmf.length; n++) {
            sum += n * pmf[n];
        }
        return sum;
    }

    /**
     * 같은 분포를 count번 더한 분포. 퍼센타일에는 maxValue 이하 구간만 필요하므로 그 뒤는 잘라서
     * 계산량을 count × maxValue × 천장 수준으로 묶는다 (모든 값이 0 이상이라 잘라도 앞쪽은 정확하다).
     */
    public static double[] sumOf(double[] pmf, int count, int maxValue) {
        double[] sum = {1.0};
        for (int i = 0; i < count; i++) {
            sum = convolve(sum, pmf, maxValue);
        }
        return sum;
    }

    /** 두 분포의 합의 분포 (maxValue 초과 구간은 버림) */
    public static double[] convolve(double[] a, double[] b, int maxValue) {
        int length = (int) Math.min((long) a.length + b.length - 1, (long) maxValue + 1);
        double[] out = new double[length];
        for (int i = 0; i < a.length && i < length; i++) {
            if (a[i] == 0.0) {
                continue;
            }
            for (int j = 0; j < b.length && i + j < length; j++) {
                out[i + j] += a[i] * b[j];
            }
        }
        return out;
    }

    /** 합의 분포에서 total이 상위 몇 %인지 (적을수록 운이 좋다) */
    public static double topPercent(double[] sumDistribution, int total) {
        double less = 0.0;
        for (int s = 0; s < total && s < sumDistribution.length; s++) {
            less += sumDistribution[s];
        }
        double equal = total < sumDistribution.length ? sumDistribution[total] : 0.0;
        return clampPercent((less + 0.5 * equal) * 100.0);
    }

    /** 5성 count개를 total회 만에 얻었을 때 상위 몇 %인지 */
    public static double pityTopPercent(BannerModel model, int count, int total) {
        return topPercent(sumOf(pityDistribution(model), count, total), total);
    }

    /** 여러 배너의 결과를 합쳐서 상위 몇 %인지. 각 배너는 (모델, 5성 개수)이고 total은 전체 사용 횟수 */
    public static double combinedTopPercent(List<PoolOutcome> outcomes, int total) {
        double[] sum = {1.0};
        for (PoolOutcome outcome : outcomes) {
            sum = convolve(sum, sumOf(pityDistribution(outcome.model()), outcome.fiveStarCount(), total), total);
        }
        return topPercent(sum, total);
    }

    /** 50/50(또는 75/25)을 played번 해서 wins번 이겼을 때 상위 몇 % (많이 이길수록 운이 좋다) */
    public static double coinTopPercent(int played, int wins, double winRate) {
        // 이항분포를 DP로 계산: 큰 n에서도 언더플로 없이 안정적이다
        double[] dist = {1.0};
        for (int i = 0; i < played; i++) {
            double[] next = new double[dist.length + 1];
            for (int w = 0; w < dist.length; w++) {
                next[w] += dist[w] * (1.0 - winRate);
                next[w + 1] += dist[w] * winRate;
            }
            dist = next;
        }
        double more = 0.0;
        for (int w = wins + 1; w < dist.length; w++) {
            more += dist[w];
        }
        return clampPercent((more + 0.5 * dist[wins]) * 100.0);
    }

    private static double clampPercent(double value) {
        return Math.max(0.0, Math.min(100.0, value));
    }

    public record PoolOutcome(BannerModel model, int fiveStarCount) {
    }
}
