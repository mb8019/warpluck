package io.github.mb8019.warpluck.luck;

import java.util.List;

/**
 * 확률 모델로 "전체 유저 분포"를 정확히 계산해서 운 퍼센타일을 구한다.
 *
 * <p>퍼센타일 정의: 나와 같은 횟수를 뽑은 무작위 유저가 나보다 운이 좋을 확률(동점은 절반).
 * 5성을 더 많이 얻었으면 운이 좋고, 개수가 같으면 그 5성들을 더 적은 횟수로 얻었을 때 운이 좋다.
 * 값이 작을수록 운이 좋다. 예) 7.1 이면 "상위 7.1%".
 *
 * <p>끝난 5성 구간만 세면 정해진 횟수 안에 빨리 끝난 구간이 더 많이 잡혀서 운이 좋은 쪽으로 치우친다.
 * 그래서 진행 중인 횟수까지 포함한 전체 횟수를 조건으로 두고 비교한다.
 * 확률 모델대로 뽑은 가상 유저의 퍼센타일이 0~100에 고르게 퍼지는지 테스트로 확인한다.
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

    /**
     * 총 totalPulls회를 뽑아 5성 count개를 completedPulls회 만에 얻었고(나머지는 진행 중), 상위 몇 %인지.
     *
     * <pre>
     * 상위 % = P(5성을 더 많이 얻음)
     *        + P(같은 개수를 더 빨리 얻음)
     *        + P(같은 개수를 같은 횟수에 얻음) / 2
     * </pre>
     * 같은 개수를 s회에 얻을 확률은 "k개 합이 s일 확률 × 남은 (n - s)회 동안 5성이 안 나올 확률"이다.
     */
    public static double pityTopPercent(BannerModel model, int count, int completedPulls, int totalPulls) {
        if (completedPulls > totalPulls) {
            throw new IllegalArgumentException("completedPulls > totalPulls");
        }
        double[] pmf = pityDistribution(model);
        double[] survival = survival(pmf);
        double[] sumK = sumOf(pmf, count, totalPulls);
        double[] sumNext = convolve(sumK, pmf, totalPulls);

        double more = 0.0;
        for (double p : sumNext) {
            more += p;
        }
        double less = 0.0;
        for (int s = 0; s < completedPulls && s < sumK.length; s++) {
            less += sumK[s] * survivalAt(survival, totalPulls - s);
        }
        double equal = completedPulls < sumK.length
                ? sumK[completedPulls] * survivalAt(survival, totalPulls - completedPulls)
                : 0.0;
        return clampPercent((more + less + 0.5 * equal) * 100.0);
    }

    /**
     * 배너별 퍼센타일을 표준점수로 바꿔 가중 평균한다 (Stouffer 방식). 각 배너의 퍼센타일이 고르게 퍼져 있으면
     * 합친 값도 고르게 퍼진다. 배너마다 확률 구조가 달라서 횟수를 그냥 더해 비교하지 않는다.
     */
    public static double combinedTopPercent(List<WeightedPercentile> percentiles) {
        double z = 0.0;
        double weightSquares = 0.0;
        for (WeightedPercentile p : percentiles) {
            z += p.weight() * normalQuantile(Math.min(Math.max(p.topPercent() / 100.0, 1e-9), 1 - 1e-9));
            weightSquares += p.weight() * p.weight();
        }
        if (weightSquares == 0.0) {
            throw new IllegalArgumentException("no percentiles to combine");
        }
        return clampPercent(normalCdf(z / Math.sqrt(weightSquares)) * 100.0);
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

    /** survival[m] = 5성 없이 m회를 넘길 확률 P(T > m) */
    static double[] survival(double[] pmf) {
        double[] survival = new double[pmf.length];
        double remaining = 1.0;
        for (int m = 0; m < pmf.length; m++) {
            remaining -= pmf[m];
            survival[m] = Math.max(0.0, remaining);
        }
        return survival;
    }

    private static double survivalAt(double[] survival, int pulls) {
        return pulls < survival.length ? survival[pulls] : 0.0;
    }

    /** 표준정규분포 누적확률 (Numerical Recipes erfc 근사, 상대 오차 1.2e-7 이하) */
    static double normalCdf(double x) {
        double z = Math.abs(x) / Math.sqrt(2.0);
        double t = 1.0 / (1.0 + 0.5 * z);
        double erfc = t * Math.exp(-z * z - 1.26551223 + t * (1.00002368 + t * (0.37409196 + t * (0.09678418
                + t * (-0.18628806 + t * (0.27886807 + t * (-1.13520398 + t * (1.48851587
                + t * (-0.82215223 + t * 0.17087277)))))))));
        return x >= 0 ? 1.0 - 0.5 * erfc : 0.5 * erfc;
    }

    /** 표준정규분포 분위수 (Acklam 근사, 상대 오차 1.2e-9 이하) */
    static double normalQuantile(double p) {
        double[] a = {-3.969683028665376e+01, 2.209460984245205e+02, -2.759285104469687e+02,
                1.383577518672690e+02, -3.066479806614716e+01, 2.506628277459239e+00};
        double[] b = {-5.447609879822406e+01, 1.615858368580409e+02, -1.556989798598866e+02,
                6.680131188771972e+01, -1.328068155288572e+01};
        double[] c = {-7.784894002430293e-03, -3.223964580411365e-01, -2.400758277161838e+00,
                -2.549732539343734e+00, 4.374664141464968e+00, 2.938163982698783e+00};
        double[] d = {7.784695709041462e-03, 3.224671290700398e-01, 2.445134137142996e+00, 3.754408661907416e+00};
        double low = 0.02425;
        if (p < low) {
            double q = Math.sqrt(-2 * Math.log(p));
            return (((((c[0] * q + c[1]) * q + c[2]) * q + c[3]) * q + c[4]) * q + c[5])
                    / ((((d[0] * q + d[1]) * q + d[2]) * q + d[3]) * q + 1);
        }
        if (p > 1 - low) {
            double q = Math.sqrt(-2 * Math.log(1 - p));
            return -(((((c[0] * q + c[1]) * q + c[2]) * q + c[3]) * q + c[4]) * q + c[5])
                    / ((((d[0] * q + d[1]) * q + d[2]) * q + d[3]) * q + 1);
        }
        double q = p - 0.5;
        double r = q * q;
        return (((((a[0] * r + a[1]) * r + a[2]) * r + a[3]) * r + a[4]) * r + a[5]) * q
                / (((((b[0] * r + b[1]) * r + b[2]) * r + b[3]) * r + b[4]) * r + 1);
    }

    private static double clampPercent(double value) {
        return Math.max(0.0, Math.min(100.0, value));
    }

    /** @param weight 데이터가 많은 배너일수록 크게 (뽑은 횟수의 제곱근) */
    public record WeightedPercentile(double topPercent, double weight) {
    }
}
