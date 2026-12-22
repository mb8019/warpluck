package io.github.mb8019.warpluck.silverpalace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.api.Test;

import io.github.mb8019.warpluck.luck.LuckCalculator;
import io.github.mb8019.warpluck.plan.PullPlan;

class SilverPalacePlanTest {

    /** 따로 짠 계산: 지금 횟수 pity에서 한 개를 얻기까지의 횟수 분포를 copies번 겹쳐(첫 개만 pity에서 시작) n번 안에 다 얻을 확률 */
    private static double chance(SilverPalaceGacha.Banner banner, int pity, int copies, int pulls) {
        int hard = banner.hardPity();
        double[] fresh = LuckCalculator.pityDistribution(banner.model());
        // 지금 pity번 쌓인 채로 시작하는 첫 개: 앞의 pity번을 넘긴 사람들만 남긴다
        double[] first = new double[hard - pity + 1];
        double survived = 0.0;
        for (int n = pity + 1; n <= hard; n++) {
            survived += fresh[n];
        }
        for (int n = pity + 1; n <= hard; n++) {
            first[n - pity] = fresh[n] / survived;
        }
        double[] total = first;
        for (int copy = 1; copy < copies; copy++) {
            double[] next = new double[total.length + hard];
            for (int a = 0; a < total.length; a++) {
                for (int b = 1; b <= hard; b++) {
                    next[a + b] += total[a] * fresh[b];
                }
            }
            total = next;
        }
        double sum = 0.0;
        for (int n = 0; n < total.length && n <= pulls; n++) {
            sum += total[n];
        }
        return sum;
    }

    @Test
    void defaultsToTheLimitedCharacterBannerAndOneGuarantee() {
        PullPlan plan = SilverPalacePlan.plan(null, 0, 1, null);

        assertThat(plan.game()).isEqualTo("silverpalace");
        assertThat(plan.banner()).isEqualTo("LIMITED_CHARACTER");
        assertThat(plan.label()).isEqualTo("기간 한정 공연");
        assertThat(plan.pulls()).isEqualTo(100);
        assertThat(plan.chance()).isEqualTo(1.0);
        assertThat(plan.worstPulls()).isEqualTo(100);
        assertThat(plan.hardPity()).isEqualTo(100);
        assertThat(plan.softPityStart()).isEqualTo(66);
        // 공지의 구간대로 계산하면 종합 확률 1.49% → 평균 67번쯤
        assertThat(plan.expectedPulls()).isCloseTo(67.11, within(0.01));
        // 카운트가 한정 5성만 세서 놓치는 일이 없다
        assertThat(plan.wantedRate()).isEqualTo(1.0);
        assertThat(plan.guaranteeAfterMiss()).isFalse();
        assertThat(plan.guaranteed()).isFalse();
        assertThat(plan.banners()).extracting(PullPlan.Option::key).containsExactly("LIMITED_CHARACTER", "LIMITED_WEAPON");
        assertThat(plan.banners()).extracting(PullPlan.Option::label).containsExactly("기간 한정 공연", "기간 한정 독백");
        assertThat(plan.banners()).extracting(PullPlan.Option::maxPity).containsExactly(99, 79);
        assertThat(plan.banners()).extracting(PullPlan.Option::maxCopies).containsExactly(7, 5);
        assertThat(plan.banners()).extracting(PullPlan.Option::weapon).containsExactly(false, true);
        assertThat(plan.curve().getLast()).isEqualTo(new PullPlan.Point(100, 1.0));
        // 배너만 고르면 그 배너의 확정 횟수
        assertThat(SilverPalacePlan.plan("LIMITED_WEAPON", 0, 1, null).pulls()).isEqualTo(80);
        assertThat(SilverPalacePlan.plan("LIMITED_WEAPON", 0, 1, null).chance()).isEqualTo(1.0);
    }

    @Test
    void beforeTheRateRisesItIsJustTheBaseRateRepeated() {
        // 50번 안에 0.4%가 한 번이라도: 1 - 0.996^50
        assertThat(SilverPalacePlan.plan("LIMITED_CHARACTER", 0, 1, 50).chance()).isCloseTo(1 - Math.pow(0.996, 50), within(1e-12));
        assertThat(SilverPalacePlan.plan("LIMITED_WEAPON", 10, 1, 30).chance()).isCloseTo(1 - Math.pow(0.996, 30), within(1e-12));
        assertThat(SilverPalacePlan.plan("LIMITED_CHARACTER", 0, 1, 0).chance()).isZero();
        // 99번 쌓였으면 다음 한 번이 확정
        PullPlan last = SilverPalacePlan.plan("LIMITED_CHARACTER", 99, 1, 1);
        assertThat(last.chance()).isEqualTo(1.0);
        assertThat(last.worstPulls()).isEqualTo(1);
        assertThat(last.expectedPulls()).isCloseTo(1.0, within(1e-12));
    }

    @Test
    void agreesWithASeparateCalculationForEveryStartAndSeveralCopies() {
        for (SilverPalaceGacha.Banner banner : new SilverPalaceGacha.Banner[] {SilverPalaceGacha.LIMITED_CHARACTER, SilverPalaceGacha.LIMITED_WEAPON}) {
            int maxCopies = banner.weapon() ? 5 : 7;
            for (int pity : new int[] {0, 1, 37, 75, 78, banner.hardPity() - 1}) {
                for (int copies : new int[] {1, 2, 3, maxCopies}) {
                    for (int pulls : new int[] {1, 40, 79, 100, 163, 240, 500, 699}) {
                        PullPlan plan = SilverPalacePlan.plan(banner.kind(), pity, copies, pulls);
                        assertThat(plan.chance()).as("%s 지금 %d, %d개, %d번", banner.label(), pity, copies, pulls)
                                .isCloseTo(chance(banner, pity, copies, pulls), within(1e-9));
                        assertThat(plan.worstPulls()).isEqualTo(copies * banner.hardPity() - pity);
                        // 확률별 횟수는 그 확률에 처음 닿는 횟수다
                        for (PullPlan.Needed needed : plan.needed()) {
                            assertThat(chance(banner, pity, copies, needed.pulls())).isGreaterThanOrEqualTo(needed.chance() - 1e-9);
                            assertThat(chance(banner, pity, copies, needed.pulls() - 1)).isLessThan(needed.chance() + 1e-9);
                        }
                    }
                }
            }
        }
    }

    @Test
    void refusesWhatIsOutOfRangeInKorean() {
        assertThatThrownBy(() -> SilverPalacePlan.plan("STANDARD_CHARACTER", 0, 1, 10)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("이 배너는 뽑기 계획을 계산하지 않아요.");
        assertThatThrownBy(() -> SilverPalacePlan.plan("nope", 0, 1, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SilverPalacePlan.plan(null, 100, 1, 10)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("지금 스택은 0~99 사이로 넣어 주세요.");
        assertThatThrownBy(() -> SilverPalacePlan.plan("LIMITED_WEAPON", 80, 1, 10)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("지금 스택은 0~79 사이로 넣어 주세요.");
        assertThatThrownBy(() -> SilverPalacePlan.plan(null, -1, 1, 10)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SilverPalacePlan.plan(null, 0, 8, 10)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("목표 개수는 1~7개 사이로 넣어 주세요.");
        assertThatThrownBy(() -> SilverPalacePlan.plan("LIMITED_WEAPON", 0, 6, 10)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("목표 개수는 1~5개 사이로 넣어 주세요.");
        assertThatThrownBy(() -> SilverPalacePlan.plan(null, 0, 0, 10)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SilverPalacePlan.plan(null, 0, 1, -1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SilverPalacePlan.plan(null, 0, 1, 2001)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("뽑을 횟수는 0~2000 사이로 넣어 주세요.");
    }
}
