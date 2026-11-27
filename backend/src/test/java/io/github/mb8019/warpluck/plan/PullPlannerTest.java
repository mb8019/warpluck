package io.github.mb8019.warpluck.plan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import java.util.Random;

import org.junit.jupiter.api.Test;

import io.github.mb8019.warpluck.game.Game;
import io.github.mb8019.warpluck.luck.BannerModel;
import io.github.mb8019.warpluck.luck.LuckCalculator;

class PullPlannerTest {

    private static final BannerModel HSR_CHARACTER = Game.STAR_RAIL.banners().get(0).model();

    private static double[] cumulativeOf(double[] pmf) {
        double[] cdf = new double[pmf.length];
        double sum = 0.0;
        for (int n = 0; n < pmf.length; n++) {
            sum += pmf[n];
            cdf[n] = sum;
        }
        return cdf;
    }

    @Test
    void oneCopyFromScratchMatchesTheLuckModel() {
        // 운 분석이 쓰는 "픽업 하나를 얻는 횟수 분포"와 같은 값이어야 한다 (계산 방법은 다르다: 그쪽은 분포를 겹쳐 더한다)
        double[] expected = cumulativeOf(LuckCalculator.featuredDistribution(HSR_CHARACTER));
        double[] cdf = PullPlanner.cumulative(HSR_CHARACTER, HSR_CHARACTER.featuredRate(), 0, false, 1);

        assertThat(cdf).hasSize(181);
        for (int n = 0; n < cdf.length; n++) {
            assertThat(cdf[n]).as("pulls %d", n).isCloseTo(expected[n], within(1e-12));
        }
    }

    @Test
    void guaranteedMeansTheNextTopRarityIsTheOne() {
        double[] expected = cumulativeOf(LuckCalculator.pityDistribution(HSR_CHARACTER));
        double[] cdf = PullPlanner.cumulative(HSR_CHARACTER, HSR_CHARACTER.featuredRate(), 0, true, 1);

        assertThat(cdf).hasSize(91);
        for (int n = 0; n < cdf.length; n++) {
            assertThat(cdf[n]).as("pulls %d", n).isCloseTo(expected[n], within(1e-12));
        }
    }

    @Test
    void severalCopiesAreSeveralIndependentRuns() {
        // 픽업을 얻으면 스택과 확정이 처음으로 돌아가므로 3개는 같은 분포 3번의 합
        double[] one = LuckCalculator.featuredDistribution(HSR_CHARACTER);
        double[] expected = cumulativeOf(LuckCalculator.sumOf(one, 3, Integer.MAX_VALUE));
        double[] cdf = PullPlanner.cumulative(HSR_CHARACTER, HSR_CHARACTER.featuredRate(), 0, false, 3);

        assertThat(cdf).hasSize(541);
        for (int n = 0; n < cdf.length; n++) {
            assertThat(cdf[n]).as("pulls %d", n).isCloseTo(expected[n], within(1e-10));
        }
    }

    @Test
    void currentPityShiftsTheOdds() {
        // 스택 89에서는 다음 한 번이 천장: 확정이면 100%, 아니면 픽업 확률 그대로
        assertThat(PullPlanner.cumulative(HSR_CHARACTER, 0.5625, 89, true, 1)).containsExactly(0.0, 1.0);
        double[] coin = PullPlanner.cumulative(HSR_CHARACTER, 0.5625, 89, false, 1);
        assertThat(coin[1]).isCloseTo(0.5625, within(1e-12));
        assertThat(coin).hasSize(92);
        // 스택이 쌓여 있으면 같은 횟수에서 확률이 더 높다
        double[] fresh = PullPlanner.cumulative(HSR_CHARACTER, 0.5625, 0, false, 1);
        double[] deep = PullPlanner.cumulative(HSR_CHARACTER, 0.5625, 70, false, 1);
        for (int n = 1; n < deep.length; n++) {
            assertThat(deep[n]).as("pulls %d", n).isGreaterThanOrEqualTo(fresh[n]);
        }
        assertThat(deep[10]).isGreaterThan(0.4);
        assertThat(fresh[10]).isLessThan(0.05);
    }

    @Test
    void curvesNeverGoDownAndEndAtCertainty() {
        for (Game game : Game.values()) {
            for (PullPlan.Option option : PullPlanner.options(game)) {
                for (int copies : new int[] {1, option.maxCopies()}) {
                    PullPlan plan = PullPlanner.plan(game, option.key(), 0, false, copies, 100);
                    double before = 0.0;
                    for (PullPlan.Point point : plan.curve()) {
                        assertThat(point.chance()).as("%s %s", game, option.key()).isBetween(before, 1.0);
                        before = point.chance();
                    }
                    assertThat(plan.curve().getLast()).isEqualTo(new PullPlan.Point(plan.worstPulls(), 1.0));
                    assertThat(plan.curve().size()).isLessThanOrEqualTo(60);
                    assertThat(plan.needed()).extracting(PullPlan.Needed::pulls).isSorted();
                    assertThat(plan.needed().getLast().pulls()).isLessThanOrEqualTo(plan.worstPulls());
                    assertThat(plan.expectedPulls()).isBetween(1.0, (double) plan.worstPulls());
                }
            }
        }
    }

    @Test
    void matchesASimulation() {
        // 계산과 따로 짠 흉내 뽑기 20만 번의 결과가 계산과 맞는지 (젠레스 W-엔진 2개, 스택 30, 확정 아님, 120회)
        BannerModel model = Game.ZZZ.banners().get(1).model();
        PullPlan plan = PullPlanner.plan(Game.ZZZ, "W_ENGINE_EVENT", 30, false, 2, 120);
        Random random = new Random(20261127);
        int runs = 200_000;
        int success = 0;
        long totalPulls = 0;
        for (int run = 0; run < runs; run++) {
            int pity = 30;
            boolean guaranteed = false;
            int got = 0;
            int pulls = 0;
            while (got < 2) {
                pulls++;
                pity++;
                if (random.nextDouble() < model.rate(pity)) {
                    pity = 0;
                    if (guaranteed || random.nextDouble() < 0.75) {
                        got++;
                        guaranteed = false;
                    } else {
                        guaranteed = true;
                    }
                }
            }
            totalPulls += pulls;
            if (pulls <= 120) {
                success++;
            }
        }
        assertThat(plan.chance()).isCloseTo(success / (double) runs, within(0.005));
        assertThat(plan.expectedPulls()).isCloseTo(totalPulls / (double) runs, within(0.5));
    }

    @Test
    void eachGameOffersItsLimitedCharacterAndWeaponBanner() {
        assertThat(PullPlanner.options(Game.GENSHIN)).extracting(PullPlan.Option::key, PullPlan.Option::weapon, PullPlan.Option::maxCopies,
                PullPlan.Option::maxPity, PullPlan.Option::wantedRate, PullPlan.Option::guaranteeAfterMiss).containsExactly(
                        org.assertj.core.groups.Tuple.tuple("CHARACTER_EVENT", false, 7, 89, 0.55, true),
                        // 픽업 무기가 둘이라 원하는 무기는 75%의 절반
                        org.assertj.core.groups.Tuple.tuple("WEAPON_EVENT", true, 5, 79, 0.375, true));
        assertThat(PullPlanner.options(Game.STAR_RAIL)).extracting(PullPlan.Option::key, PullPlan.Option::wantedRate)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("CHARACTER_EVENT", 0.5625), org.assertj.core.groups.Tuple.tuple("LIGHT_CONE_EVENT", 0.75));
        assertThat(PullPlanner.options(Game.ZZZ)).extracting(PullPlan.Option::key, PullPlan.Option::wantedRate)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("AGENT_EVENT", 0.5), org.assertj.core.groups.Tuple.tuple("W_ENGINE_EVENT", 0.75));
        // 명조 무기는 늘 픽업이라 놓치는 일이 없다: 가장 나쁜 경우가 천장 한 번
        assertThat(PullPlanner.options(Game.WUTHERING_WAVES)).extracting(PullPlan.Option::key, PullPlan.Option::wantedRate, PullPlan.Option::guaranteeAfterMiss)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("CHARACTER_EVENT", 0.5, true), org.assertj.core.groups.Tuple.tuple("WEAPON_EVENT", 1.0, false));
        assertThat(PullPlanner.plan(Game.WUTHERING_WAVES, "WEAPON_EVENT", 0, true, 1, 80).worstPulls()).isEqualTo(80);
        assertThat(PullPlanner.plan(Game.WUTHERING_WAVES, "WEAPON_EVENT", 0, true, 1, 80).guaranteed()).isFalse();
    }

    @Test
    void planForACommonQuestion() {
        // 스타레일 캐릭터, 스택 0, 확정 아님: 90회면 절반을 조금 넘고, 평균은 5성 평균 간격(62.5회) × (1 + 놓칠 확률 43.75%)
        PullPlan plan = PullPlanner.plan(Game.STAR_RAIL, null, 0, false, 1, 90);
        assertThat(plan.banner()).isEqualTo("CHARACTER_EVENT");
        assertThat(plan.label()).isEqualTo("캐릭터 이벤트 워프");
        assertThat(plan.worstPulls()).isEqualTo(180);
        assertThat(plan.expectedPulls()).isCloseTo(LuckCalculator.expectedValue(LuckCalculator.pityDistribution(HSR_CHARACTER)) * 1.4375, within(1e-9));
        // 90회 안에는 5성이 꼭 나오니 한 번에 맞힐 확률(56.25%)보다는 높다
        assertThat(plan.chance()).isBetween(0.5625, 0.75);
        assertThat(plan.needed()).extracting(PullPlan.Needed::chance).containsExactly(0.5, 0.75, 0.9, 0.99);
        // 뽑을 횟수가 가장 나쁜 경우를 넘으면 100%
        assertThat(PullPlanner.plan(Game.STAR_RAIL, null, 0, false, 1, 500).chance()).isEqualTo(1.0);
        assertThat(PullPlanner.plan(Game.STAR_RAIL, null, 0, false, 1, 0).chance()).isZero();
    }

    @Test
    void refusesValuesOutOfRange() {
        assertThatThrownBy(() -> PullPlanner.plan(Game.GENSHIN, "STANDARD", 0, false, 1, 10)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("이 배너는");
        assertThatThrownBy(() -> PullPlanner.plan(Game.GENSHIN, "CHARACTER_EVENT", 90, false, 1, 10)).hasMessageContaining("0~89");
        assertThatThrownBy(() -> PullPlanner.plan(Game.GENSHIN, "CHARACTER_EVENT", -1, false, 1, 10)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PullPlanner.plan(Game.GENSHIN, "WEAPON_EVENT", 0, false, 6, 10)).hasMessageContaining("1~5개");
        assertThatThrownBy(() -> PullPlanner.plan(Game.GENSHIN, "CHARACTER_EVENT", 0, false, 0, 10)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PullPlanner.plan(Game.GENSHIN, "CHARACTER_EVENT", 0, false, 1, 2001)).hasMessageContaining("0~2000");
    }
}
