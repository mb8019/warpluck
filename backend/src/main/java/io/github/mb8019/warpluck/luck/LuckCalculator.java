package io.github.mb8019.warpluck.luck;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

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
            if (isZero(sum)) {
                // maxValue 안에 count개가 들어갈 확률이 double로 표현할 수 없을 만큼 작아졌다: 더 더해도 0이다
                return sum;
            }
        }
        return sum;
    }

    private static boolean isZero(double[] values) {
        for (double value : values) {
            if (value != 0.0) {
                return false;
            }
        }
        return true;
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
        return pityRank(model, count, completedPulls, totalPulls).topPercent();
    }

    /** {@link #pityTopPercent}의 재료: 나보다 운이 좋을 확률과 나와 같은 결과일 확률 */
    public static Rank pityRank(BannerModel model, int count, int completedPulls, int totalPulls) {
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
        return new Rank(more + less, equal);
    }

    /**
     * 배너 하나의 결과를 종합용 점수로 바꾼다.
     *
     * <p>뽑은 횟수가 적으면 가능한 결과가 몇 가지뿐이라(예: 30회에 5성 0개가 대부분) 퍼센타일을 그대로 정규분포
     * 점수로 바꿔 더하면 종합 퍼센타일이 고르게 퍼지지 않는다. 그래서 그 배너에서 나올 수 있는 모든 결과의 점수와
     * 확률을 함께 넘겨서, 합칠 때 합친 점수의 정확한 분포에서 퍼센타일을 구한다.
     */
    public static Score bannerScore(BannerModel model, Rank rank, int totalPulls) {
        if (totalPulls > EXACT_DISTRIBUTION_LIMIT) {
            // 횟수가 많으면 결과가 촘촘해서 표준정규분포로 봐도 된다 (계산량과 메모리도 묶는다)
            return new Score(normalQuantile(clampProbability(rank.topPercent() / 100.0)), null);
        }
        return new Score(expectedNormalScore(rank.luckier(), rank.tie()), scoreDistribution(model, totalPulls));
    }

    /** 결과를 모두 나열해 점수 분포를 구하는 최대 횟수 */
    static final int EXACT_DISTRIBUTION_LIMIT = 600;
    private static final Cache<DistributionKey, ScoreDistribution> DISTRIBUTIONS = Caffeine.newBuilder()
            .maximumWeight(3_000_000)
            .weigher((DistributionKey key, ScoreDistribution distribution) -> distribution.z().length)
            .build();

    private record DistributionKey(BannerModel model, int totalPulls) {
    }

    /**
     * totalPulls회 뽑은 유저들의 점수 분포: 가능한 모든 결과(최고 등급 개수, 그걸 얻는 데 쓴 횟수)를
     * 운 좋은 순서로 나열하고, 각 결과의 점수(동점 구간 안 표준정규 점수의 기대값)와 확률을 구한다.
     */
    static ScoreDistribution scoreDistribution(BannerModel model, int totalPulls) {
        return DISTRIBUTIONS.get(new DistributionKey(model, totalPulls), key -> computeScoreDistribution(model, totalPulls));
    }

    private static ScoreDistribution computeScoreDistribution(BannerModel model, int n) {
        double[] pmf = pityDistribution(model);
        double[] survival = survival(pmf);
        // sums.get(k)[s] = 최고 등급 k개를 정확히 s회에 얻을 확률 (s <= n)
        List<double[]> sums = new ArrayList<>();
        double[] sum = {1.0};
        while (true) {
            sums.add(sum);
            double reachable = 0.0;
            for (double p : sum) {
                reachable += p;
            }
            if (reachable < 1e-15 || sums.size() > n) {
                break;
            }
            sum = convolve(sum, pmf, n);
        }
        List<Double> scores = new ArrayList<>();
        List<Double> probabilities = new ArrayList<>();
        double luckier = 0.0;
        for (int k = sums.size() - 1; k >= 0; k--) {
            double[] sumK = sums.get(k);
            for (int s = 0; s < sumK.length; s++) {
                double tie = sumK[s] * survivalAt(survival, n - s);
                if (tie <= 0.0) {
                    continue;
                }
                scores.add(expectedNormalScore(luckier, tie));
                probabilities.add(tie);
                luckier += tie;
            }
        }
        return new ScoreDistribution(
                scores.stream().mapToDouble(Double::doubleValue).toArray(),
                probabilities.stream().mapToDouble(Double::doubleValue).toArray());
    }

    /** 표준정규분포에서 퍼센타일이 [luckier, luckier + tie] 구간에 들어갈 때의 점수 기대값 */
    static double expectedNormalScore(double luckier, double tie) {
        double lo = clampProbability(luckier);
        double hi = clampProbability(luckier + tie);
        if (hi - lo < 1e-12) {
            return normalQuantile(clampProbability(luckier + tie / 2));
        }
        return (normalDensity(normalQuantile(lo)) - normalDensity(normalQuantile(hi))) / (hi - lo);
    }

    private static double clampProbability(double p) {
        return Math.min(Math.max(p, 1e-15), 1 - 1e-15);
    }

    private static double normalDensity(double x) {
        return Math.exp(-0.5 * x * x) / Math.sqrt(2 * Math.PI);
    }

    /**
     * 합친 점수의 분포를 나누는 칸 수. 배너마다 점수를 칸에 맞춰 반올림하므로 배너가 여럿이면 오차가 쌓인다.
     * 3만여 칸이면 퍼센트로 0.1%p 안쪽이고, 합성곱은 FFT로 해서 빠르다.
     */
    private static final int COMBINE_BINS = 32_768;

    /**
     * 배너별 점수를 뽑은 횟수의 제곱근으로 가중해 더한 점수가, 같은 횟수를 뽑은 무작위 유저 사이에서 상위 몇 %인지.
     * 배너마다 점수 분포를 칸에 나눠 담아 합성곱해서, 합친 점수의 분포를 정확히(칸 크기 오차 안에서) 구한다.
     * 배너마다 확률 구조가 달라서 횟수를 그냥 더해 비교하지 않는다.
     */
    public static double combinedTopPercent(List<WeightedScore> scores) {
        if (scores.isEmpty()) {
            throw new IllegalArgumentException("no scores to combine");
        }
        double span = 0.0;
        for (WeightedScore score : scores) {
            span += score.weight() * (maxScore(score.score()) - minScore(score.score()));
        }
        double width = Math.max(span / COMBINE_BINS, 1e-9);
        double[] combined = {1.0};
        long combinedMin = 0;
        long observed = 0;
        for (WeightedScore score : scores) {
            double weight = score.weight();
            long min = (long) Math.floor(weight * minScore(score.score()) / width);
            long max = (long) Math.ceil(weight * maxScore(score.score()) / width);
            double[] histogram = new double[(int) (max - min + 1)];
            ScoreDistribution distribution = score.score().distribution();
            if (distribution != null) {
                for (int a = 0; a < distribution.z().length; a++) {
                    histogram[(int) (Math.round(weight * distribution.z()[a] / width) - min)] += distribution.p()[a];
                }
            } else {
                for (long bin = min; bin <= max; bin++) {
                    histogram[(int) (bin - min)] = normalCdf((bin + 0.5) * width / weight) - normalCdf((bin - 0.5) * width / weight);
                }
            }
            combined = (long) combined.length * histogram.length > 1_000_000
                    ? convolveFft(combined, histogram)
                    : convolve(combined, histogram, Integer.MAX_VALUE);
            combinedMin += min;
            observed += Math.round(weight * score.score().z() / width);
        }
        double total = 0.0;
        double luckier = 0.0;
        double tie = 0.0;
        for (int i = 0; i < combined.length; i++) {
            total += combined[i];
            if (combinedMin + i < observed) {
                luckier += combined[i];
            } else if (combinedMin + i == observed) {
                tie += combined[i];
            }
        }
        // 점수가 작을수록 운이 좋다: 나보다 작은 점수 + 같은 점수의 절반
        return clampPercent((luckier + 0.5 * tie) / total * 100.0);
    }

    /** 긴 두 분포의 합성곱을 FFT로 구한다 (직접 곱하면 길이의 제곱만큼 걸린다). 반올림 오차로 생긴 아주 작은 음수는 0으로 */
    static double[] convolveFft(double[] a, double[] b) {
        int length = a.length + b.length - 1;
        int size = Integer.highestOneBit(length) == length ? length : Integer.highestOneBit(length) << 1;
        double[] aRe = Arrays.copyOf(a, size);
        double[] aIm = new double[size];
        double[] bRe = Arrays.copyOf(b, size);
        double[] bIm = new double[size];
        fft(aRe, aIm, false);
        fft(bRe, bIm, false);
        for (int i = 0; i < size; i++) {
            double re = aRe[i] * bRe[i] - aIm[i] * bIm[i];
            aIm[i] = aRe[i] * bIm[i] + aIm[i] * bRe[i];
            aRe[i] = re;
        }
        fft(aRe, aIm, true);
        double[] out = new double[length];
        for (int i = 0; i < length; i++) {
            out[i] = Math.max(0.0, aRe[i]);
        }
        return out;
    }

    /** 제자리 반복 FFT (길이는 2의 거듭제곱). inverse면 역변환하고 길이로 나눈다 */
    private static void fft(double[] re, double[] im, boolean inverse) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) {
                j ^= bit;
            }
            j ^= bit;
            if (i < j) {
                double t = re[i];
                re[i] = re[j];
                re[j] = t;
                t = im[i];
                im[i] = im[j];
                im[j] = t;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double angle = 2 * Math.PI / len * (inverse ? 1 : -1);
            double stepRe = Math.cos(angle);
            double stepIm = Math.sin(angle);
            for (int start = 0; start < n; start += len) {
                double wRe = 1.0;
                double wIm = 0.0;
                for (int k = 0; k < len / 2; k++) {
                    int even = start + k;
                    int odd = even + len / 2;
                    double oddRe = re[odd] * wRe - im[odd] * wIm;
                    double oddIm = re[odd] * wIm + im[odd] * wRe;
                    re[odd] = re[even] - oddRe;
                    im[odd] = im[even] - oddIm;
                    re[even] += oddRe;
                    im[even] += oddIm;
                    double nextRe = wRe * stepRe - wIm * stepIm;
                    wIm = wRe * stepIm + wIm * stepRe;
                    wRe = nextRe;
                }
            }
        }
        if (inverse) {
            for (int i = 0; i < n; i++) {
                re[i] /= n;
                im[i] /= n;
            }
        }
    }

    private static double minScore(Score score) {
        return score.distribution() == null ? -8.0 : Arrays.stream(score.distribution().z()).min().orElse(0.0);
    }

    private static double maxScore(Score score) {
        return score.distribution() == null ? 8.0 : Arrays.stream(score.distribution().z()).max().orElse(0.0);
    }

    /** 50/50(또는 75/25)을 played번 해서 wins번 이겼을 때 상위 몇 % (많이 이길수록 운이 좋다) */
    public static double coinTopPercent(int played, int wins, double winRate) {
        if (winRate >= 1.0 || winRate <= 0.0) {
            // 결과가 하나로 정해져 있다: 그 결과면 동점(50%), 아니면 끝
            int certain = winRate >= 1.0 ? played : 0;
            return wins == certain ? 50.0 : wins < certain ? 100.0 : 0.0;
        }
        // 이항분포 확률을 앞 항에서 차례로 구한다 (판정 수에 비례하는 시간).
        // 평소에는 그대로 곱해서 18.75% 같은 값이 정확히 나오게 하고, 판정이 아주 많아 (1-p)^n이 언더플로하면 로그로 계산한다
        double logLose = Math.log1p(-winRate);
        boolean linear = played * logLose > -700;
        double ratio = winRate / (1.0 - winRate);
        double logRatio = Math.log(winRate) - logLose;
        double pmf = linear ? Math.pow(1.0 - winRate, played) : 0.0;
        double logPmf = played * logLose;
        double more = 0.0;
        double equal = 0.0;
        for (int w = 0; w <= played; w++) {
            if (w > 0) {
                double step = (double) (played - w + 1) / w;
                pmf *= step * ratio;
                logPmf += Math.log(step) + logRatio;
            }
            double p = linear ? pmf : Math.exp(logPmf);
            if (w == wins) {
                equal = p;
            } else if (w > wins) {
                more += p;
            }
        }
        return clampPercent((more + 0.5 * equal) * 100.0);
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

    /**
     * @param luckier 나보다 운이 좋을 확률
     * @param tie     나와 같은 결과일 확률
     */
    public record Rank(double luckier, double tie) {

        /** 상위 몇 % (동점은 절반) */
        public double topPercent() {
            return clampPercent((luckier + 0.5 * tie) * 100.0);
        }
    }

    /**
     * @param z            종합용 점수 (작을수록 운이 좋음)
     * @param distribution 이 배너에서 나올 수 있는 점수와 확률. null이면 표준정규분포로 본다 (뽑은 횟수가 많을 때)
     */
    public record Score(double z, ScoreDistribution distribution) {
    }

    /** 운 좋은 순서로 나열한 결과별 점수와 확률 */
    public record ScoreDistribution(double[] z, double[] p) {
    }

    /** @param weight 데이터가 많은 배너일수록 크게 (뽑은 횟수의 제곱근) */
    public record WeightedScore(Score score, double weight) {
    }
}
