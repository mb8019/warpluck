package io.github.mb8019.warpluck.analysis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import io.github.mb8019.warpluck.TestFixtures;
import io.github.mb8019.warpluck.gacha.GachaRecord;
import io.github.mb8019.warpluck.game.BannerType;
import io.github.mb8019.warpluck.game.Game;

/**
 * 모델대로 뽑은 가상 유저라면 종합 퍼센타일의 평균이 50이고, 운 좋은 쪽 꼬리도 비율대로 나와야 한다.
 * 뽑은 횟수가 적은 계정은 배너별 결과가 몇 가지뿐이라, 배너별 퍼센타일을 그대로 정규분포 점수로 합치면 평균이
 * 운 좋은 쪽으로 쏠렸다. (5성이 하나도 없는 사람끼리는 동점이라 "운 나쁨" 쪽 끝은 원래 비어 있다)
 */
class OverallCalibrationTest {

    private final AnalysisService service = new AnalysisService(new PityAnalyzer(TestFixtures.standardPool()));

    @ParameterizedTest
    @EnumSource(Game.class)
    void overallPercentileIsUniformForLightAccounts(Game game) {
        for (int maxPulls : new int[] {30, 90}) {
            Random random = new Random(game.ordinal() * 1_000L + maxPulls);
            double[] percentiles = new double[1_000];
            for (int i = 0; i < percentiles.length; i++) {
                percentiles[i] = service.analyze(game, simulate(game, random, maxPulls), true).overall().topPercent();
            }
            String label = game.slug() + " 1~" + maxPulls + "회";
            // 동점의 절반을 더하는 정의라 평균은 정확히 50이어야 한다 (치우침이 없는지)
            assertThat(Arrays.stream(percentiles).average().orElseThrow()).as(label + " 평균").isCloseTo(50.0, within(2.0));
            // 운 좋은 쪽 꼬리도 비율대로 나와야 한다. 횟수가 아주 적으면 결과가 큰 덩어리(동점)로 묶여서
            // 경계마다 덩어리 크기만큼 어긋날 수 있어 여유를 더 둔다
            double slack = maxPulls <= 30 ? 0.05 : 0.035;
            assertThat(1 - share(percentiles, 10)).as(label + " 상위 10% 미만 비율").isCloseTo(0.10, within(0.03));
            assertThat(1 - share(percentiles, 25)).as(label + " 상위 25% 미만 비율").isCloseTo(0.25, within(slack));
        }
    }

    private static double share(double[] percentiles, double atLeast) {
        return Arrays.stream(percentiles).filter(p -> p >= atLeast).count() / (double) percentiles.length;
    }

    /** 운 계산하는 배너마다 1~maxPulls회를 확률 모델대로 뽑는다 */
    private static List<GachaRecord> simulate(Game game, Random random, int maxPulls) {
        List<GachaRecord> records = new ArrayList<>();
        long n = 0;
        for (BannerType banner : game.banners()) {
            if (!banner.scored()) {
                continue;
            }
            int pulls = 1 + random.nextInt(maxPulls);
            int pity = 0;
            for (int i = 0; i < pulls; i++) {
                pity++;
                boolean top = random.nextDouble() < banner.model().rate(pity);
                records.add(TestFixtures.pull(++n, banner.queryValue(), top ? "featured" : "20000",
                        top ? game.topRank() : game.topRank() - 2));
                if (top) {
                    pity = 0;
                }
            }
        }
        return records;
    }
}
