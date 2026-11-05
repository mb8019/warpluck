package io.github.mb8019.warpluck.bluearchive;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;

import io.github.mb8019.warpluck.config.UserFacingException;
import io.github.mb8019.warpluck.luck.LuckCalculator;

class RecruitmentLuckTest {

    private static RecruitmentLuckRequest.StackInput stack(String kind, int current, Integer... pickups) {
        return new RecruitmentLuckRequest.StackInput(kind, List.of(pickups), current);
    }

    private static RecruitmentLuck.Result calculate(RecruitmentLuckRequest.StackInput... stacks) {
        return RecruitmentLuck.calculate(new RecruitmentLuckRequest(List.of(stacks)));
    }

    @Test
    void modelFollowsTheStackRules() {
        double[] pmf = LuckCalculator.pityDistribution(RecruitmentLuck.MODEL);
        double beforeHalf = 0.0;
        for (int n = 1; n < 100; n++) {
            beforeHalf += pmf[n];
        }
        // 99번 안에 0.7%가 한 번이라도 나올 확률, 100번째는 남은 사람의 절반, 200번째는 남은 사람 모두
        assertThat(beforeHalf).isCloseTo(1 - Math.pow(0.993, 99), within(1e-12));
        assertThat(pmf[100]).isCloseTo(Math.pow(0.993, 99) * 0.5, within(1e-12));
        assertThat(pmf[200]).isCloseTo(Math.pow(0.993, 99) * 0.5 * Math.pow(0.993, 99), within(1e-12));
        assertThat(pmf).hasSize(201);
        assertThat(java.util.Arrays.stream(pmf).sum()).isCloseTo(1.0, within(1e-12));
        assertThat(LuckCalculator.expectedValue(pmf)).isCloseTo(90.07, within(0.01));
    }

    @Test
    void earlyPickupsAreLuckyAndHardPityIsUnlucky() {
        RecruitmentLuck.Result lucky = calculate(stack("NORMAL", 0, 3, 8, 12));
        RecruitmentLuck.Result unlucky = calculate(stack("NORMAL", 150, 200, 200, 200));

        assertThat(lucky.overall().topPercent()).isLessThan(1.0);
        assertThat(unlucky.overall().topPercent()).isGreaterThan(99.0);
        assertThat(lucky.overall().averagePity()).isEqualTo(7.7);
        assertThat(lucky.overall().expectedAveragePity()).isEqualTo(90.1);
        // 스택이 하나뿐이면 종합은 그 스택 결과 그대로
        assertThat(lucky.stacks().getFirst().luck().topPercent()).isEqualTo(lucky.overall().topPercent());
    }

    @Test
    void countsTheFiftyFiftyAtTheHundredthRecruitment() {
        // 100에 나옴(승), 150·200에 나옴(100번째에서 짐), 지금 120(이미 100번째에서 짐), 40은 100번째에 닿지 않음
        RecruitmentLuck.Stack result = calculate(stack("NORMAL", 120, 100, 150, 200, 40)).stacks().getFirst();

        assertThat(result.halfPity().played()).isEqualTo(4);
        assertThat(result.halfPity().won()).isEqualTo(1);
        assertThat(result.halfPity().winRate()).isEqualTo(0.5);
        // 4전 1승: 2승 이상(11/16) + 1승의 절반(4/16 ÷ 2) = 81.25%
        assertThat(result.halfPity().topPercent()).isEqualTo(81.3);
        assertThat(result.luck().pulls()).isEqualTo(610);
        assertThat(result.pickups()).isEqualTo(4);
        assertThat(result.current()).isEqualTo(120);
        // 100번째에 닿지 않았으면 50% 결과가 없다
        assertThat(calculate(stack("NORMAL", 30, 40)).stacks().getFirst().halfPity()).isNull();
    }

    @Test
    void combinesBothStacksAndSkipsEmptyOnes() {
        // 화면은 한정 픽업을 먼저 보낸다: 결과도 보낸 순서대로
        RecruitmentLuck.Result result = calculate(stack("SPECIAL", 130, 12), stack("NORMAL", 57, 41, 100));

        assertThat(result.stacks()).extracting(RecruitmentLuck.Stack::label).containsExactly("한정 픽업", "일반 모집 스택");
        assertThat(result.overall().fiveStarCount()).isEqualTo(3);
        assertThat(result.overall().pulls()).isEqualTo(57 + 41 + 100 + 130 + 12);
        assertThat(result.pickupRate()).isEqualTo(0.007);
        assertThat(result.halfPity()).isEqualTo(100);
        assertThat(result.hardPity()).isEqualTo(200);

        RecruitmentLuck.Result empty = calculate(stack("NORMAL", 0), stack("SPECIAL", 0));
        assertThat(empty.overall()).isNull();
        assertThat(empty.stacks()).allSatisfy(stack -> assertThat(stack.luck()).isNull());
    }

    @Test
    void percentilesOfSimulatedPlayersAreUniform() {
        // 모델대로 모집한 가상 선생님들의 상위 %가 0~100에 고르게 퍼져야 한다 (치우치면 계산이 틀린 것)
        Random random = new Random(7);
        List<Double> percents = new ArrayList<>();
        for (int player = 0; player < 400; player++) {
            int pulls = 50 + random.nextInt(500);
            List<Integer> pickups = new ArrayList<>();
            int stack = 0;
            for (int i = 0; i < pulls; i++) {
                stack++;
                double rate = stack >= 200 ? 1.0 : stack == 100 ? 0.5 : 0.007;
                if (random.nextDouble() < rate) {
                    pickups.add(stack);
                    stack = 0;
                }
            }
            percents.add(calculate(new RecruitmentLuckRequest.StackInput("NORMAL", pickups, stack)).overall().topPercent());
        }
        Collections.sort(percents);
        double mean = percents.stream().mapToDouble(Double::doubleValue).average().orElseThrow();
        assertThat(mean).isCloseTo(50.0, within(4.0));
        assertThat(percents.get(100)).isCloseTo(25.0, within(7.0));
        assertThat(percents.get(300)).isCloseTo(75.0, within(7.0));
    }

    @Test
    void rejectsBadInput() {
        assertThatThrownBy(() -> RecruitmentLuck.calculate(new RecruitmentLuckRequest(List.of()))).isInstanceOf(UserFacingException.class);
        assertThatThrownBy(() -> RecruitmentLuck.calculate(null)).isInstanceOf(UserFacingException.class);
        assertThatThrownBy(() -> calculate(stack("NORMAL", 0), stack("NORMAL", 0))).isInstanceOf(UserFacingException.class);
        assertThatThrownBy(() -> calculate(stack("ARCHIVE", 0))).hasMessage("모집 스택 종류가 올바르지 않아요.");
        assertThatThrownBy(() -> calculate(stack("NORMAL", 200))).hasMessage("지금 스택은 0~199 사이로 넣어 주세요.");
        assertThatThrownBy(() -> calculate(stack("NORMAL", -1))).isInstanceOf(UserFacingException.class);
        assertThatThrownBy(() -> calculate(stack("NORMAL", 0, 201))).hasMessage("픽업이 나온 스택은 1~200 사이로 넣어 주세요.");
        assertThatThrownBy(() -> calculate(stack("NORMAL", 0, 0))).isInstanceOf(UserFacingException.class);
        assertThatThrownBy(() -> calculate(new RecruitmentLuckRequest.StackInput("NORMAL", Collections.singletonList(null), 0)))
                .isInstanceOf(UserFacingException.class);
        assertThatThrownBy(() -> calculate(new RecruitmentLuckRequest.StackInput("NORMAL", Collections.nCopies(101, 50), 0)))
                .hasMessage("일반 모집 스택 기록은 100개까지 넣을 수 있어요.");
        // 비어 있는 값은 기본값(기록 없음, 스택 0)으로 본다
        assertThat(calculate(new RecruitmentLuckRequest.StackInput("SPECIAL", null, null)).overall()).isNull();
    }

    @Test
    void largestInputStaysFast() {
        long start = System.nanoTime();
        calculate(new RecruitmentLuckRequest.StackInput("NORMAL", Collections.nCopies(100, 200), 199),
                new RecruitmentLuckRequest.StackInput("SPECIAL", Collections.nCopies(100, 150), 199));
        // 가장 큰 입력(두 스택 모두 기록 100개)도 한 번 계산이 몇 초씩 걸리지 않아야 한다
        assertThat((System.nanoTime() - start) / 1e9).isLessThan(3.0);
    }
}
