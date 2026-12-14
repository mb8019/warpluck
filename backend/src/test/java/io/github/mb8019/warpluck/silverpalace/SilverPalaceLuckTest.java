package io.github.mb8019.warpluck.silverpalace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import io.github.mb8019.warpluck.config.UserFacingException;

class SilverPalaceLuckTest {

    private static SilverPalaceLuckRequest.StackInput stack(String kind, Integer current, Integer... pickups) {
        return new SilverPalaceLuckRequest.StackInput(kind, pickups == null ? null : Arrays.asList(pickups), current);
    }

    private static SilverPalaceLuck.Result calculate(SilverPalaceLuckRequest.StackInput... stacks) {
        return SilverPalaceLuck.calculate(new SilverPalaceLuckRequest(Arrays.asList(stacks)));
    }

    private static void refused(String message, SilverPalaceLuckRequest request) {
        assertThatThrownBy(() -> SilverPalaceLuck.calculate(request)).isInstanceOfSatisfying(UserFacingException.class, e -> {
            assertThat(e.status()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(e.getMessage()).isEqualTo(message);
        });
    }

    @Test
    void earlyOnesAreLuckyAndGuaranteesAreUnlucky() {
        SilverPalaceLuck.Result lucky = calculate(stack("LIMITED_CHARACTER", 0, 3, 8, 12));
        SilverPalaceLuck.Result unlucky = calculate(stack("LIMITED_CHARACTER", 70, 100, 100, 100));
        SilverPalaceLuck.Result plain = calculate(stack("LIMITED_CHARACTER", 0, 71, 71, 71));

        assertThat(lucky.overall().topPercent()).isLessThan(1.0);
        assertThat(unlucky.overall().topPercent()).isGreaterThan(95.0);
        assertThat(plain.overall().topPercent()).isBetween(25.0, 75.0);
        assertThat(lucky.overall().averagePity()).isEqualTo(7.7);
        // 공지의 종합 확률 1.4% → 평균 71번쯤
        assertThat(lucky.overall().expectedAveragePity()).isCloseTo(71.1, within(0.05));
        assertThat(lucky.overall().fiveStarCount()).isEqualTo(3);
        assertThat(lucky.overall().pulls()).isEqualTo(23);
        // 묶음이 하나뿐이면 종합은 그 묶음 결과 그대로
        assertThat(lucky.stacks().getFirst().luck().topPercent()).isEqualTo(lucky.overall().topPercent());
    }

    @Test
    void theSameNumbersMeanDifferentLuckOnDifferentBanners() {
        // 60번째에 나옴: 한정 공연(평균 71)에서는 평균보다 빠르고 상설(평균 55)에서는 늦다
        double limited = calculate(stack("LIMITED_CHARACTER", 0, 60, 60, 60, 60)).overall().topPercent();
        double standard = calculate(stack("STANDARD_CHARACTER", 0, 60, 60, 60, 60)).overall().topPercent();

        assertThat(limited).isLessThan(50.0);
        assertThat(standard).isGreaterThan(50.0);
        assertThat(calculate(stack("LIMITED_WEAPON", 0, 10)).stacks().getFirst().luck().expectedAveragePity()).isCloseTo(66.8, within(0.05));
        assertThat(calculate(stack("STANDARD_WEAPON", 0, 10)).stacks().getFirst().luck().expectedAveragePity()).isCloseTo(55.4, within(0.05));
    }

    @Test
    void moreCurrentPullsWithoutOneIsWorseLuck() {
        double before = -1.0;
        for (int current : new int[] {1, 20, 50, 78, 90, 99}) {
            double top = calculate(stack("LIMITED_CHARACTER", current)).overall().topPercent();
            assertThat(top).as("지금 %d", current).isGreaterThanOrEqualTo(before);
            before = top;
        }
        // 아직 나온 것이 없으면 평균은 없다
        assertThat(calculate(stack("LIMITED_CHARACTER", 40)).overall().averagePity()).isNull();
        assertThat(calculate(stack("LIMITED_CHARACTER", 40)).stacks().getFirst().pickups()).isZero();
    }

    @Test
    void answersInScreenOrderWithTheOfficialNumbersAndCombines() {
        // 보낸 순서와 상관없이 화면 순서(한정 공연, 한정 독백, 상설 공연, 상설 독백)로 답한다
        SilverPalaceLuck.Result result = calculate(stack("STANDARD_WEAPON", 0), stack("LIMITED_WEAPON", 12, 30), stack("LIMITED_CHARACTER", 57, 41, 100),
                stack("STANDARD_CHARACTER", 5, 80));

        assertThat(result.stacks()).extracting(SilverPalaceLuck.Stack::label).containsExactly("기간 한정 공연", "기간 한정 독백", "상설 공연", "상설 독백");
        assertThat(result.stacks()).extracting(SilverPalaceLuck.Stack::target).containsExactly("한정 5성 캐릭터", "한정 5성 동기", "5성 캐릭터", "5성 동기");
        assertThat(result.stacks()).extracting(SilverPalaceLuck.Stack::hardPity).containsExactly(100, 80, 80, 80);
        assertThat(result.stacks()).extracting(SilverPalaceLuck.Stack::baseRate).containsExactly(0.004, 0.004, 0.008, 0.008);
        assertThat(result.stacks()).extracting(SilverPalaceLuck.Stack::officialRate).containsExactly(0.014, 0.015, 0.018, 0.018);
        assertThat(result.stacks()).extracting(SilverPalaceLuck.Stack::rampStart).containsExactly(79, 76, 70, 70);
        assertThat(result.stacks()).extracting(SilverPalaceLuck.Stack::weapon).containsExactly(false, true, false, true);
        assertThat(result.stacks()).extracting(SilverPalaceLuck.Stack::current).containsExactly(57, 12, 5, 0);
        // 적은 것이 없는 묶음은 운이 없고 종합에서 빠진다
        assertThat(result.stacks().get(3).luck()).isNull();
        assertThat(result.overall().fiveStarCount()).isEqualTo(4);
        assertThat(result.overall().pulls()).isEqualTo(57 + 41 + 100 + 12 + 30 + 5 + 80);
        assertThat(result.overall().completedPulls()).isEqualTo(41 + 100 + 30 + 80);
        assertThat(result.overall().topPercent()).isBetween(0.1, 99.9);
        // 모두 비어 있으면 종합도 없다
        assertThat(calculate(stack("LIMITED_CHARACTER", 0)).overall()).isNull();
        assertThat(calculate(stack("LIMITED_CHARACTER", null, (Integer[]) null)).overall()).isNull();
    }

    @Test
    void takesTheGuaranteeCountItselfAndAHundredRecords() {
        assertThat(calculate(stack("LIMITED_CHARACTER", 99, 100)).overall().pulls()).isEqualTo(199);
        assertThat(calculate(stack("LIMITED_WEAPON", 79, 80)).overall().pulls()).isEqualTo(159);
        Integer[] many = Collections.nCopies(SilverPalaceLuck.MAX_PICKUPS, 50).toArray(Integer[]::new);
        assertThat(calculate(stack("STANDARD_CHARACTER", 0, many)).overall().fiveStarCount()).isEqualTo(100);
    }

    @Test
    void refusesWhatDoesNotFitInKorean() {
        refused("개막 기록이 올바르지 않아요.", null);
        refused("개막 기록이 올바르지 않아요.", new SilverPalaceLuckRequest(null));
        refused("개막 기록이 올바르지 않아요.", new SilverPalaceLuckRequest(List.of()));
        refused("개막 기록이 올바르지 않아요.", new SilverPalaceLuckRequest(Collections.singletonList(null)));
        // 같은 묶음을 두 번, 묶음이 다섯 개
        refused("개막 기록이 올바르지 않아요.", new SilverPalaceLuckRequest(List.of(stack("LIMITED_CHARACTER", 0, 5), stack("LIMITED_CHARACTER", 0, 6))));
        List<SilverPalaceLuckRequest.StackInput> five = new ArrayList<>();
        for (String kind : List.of("LIMITED_CHARACTER", "LIMITED_WEAPON", "STANDARD_CHARACTER", "STANDARD_WEAPON", "DEBUT")) {
            five.add(stack(kind, 0));
        }
        refused("개막 기록이 올바르지 않아요.", new SilverPalaceLuckRequest(five));
        refused("개막 종류가 올바르지 않아요.", new SilverPalaceLuckRequest(List.of(stack("DEBUT", 0, 5))));
        refused("개막 종류가 올바르지 않아요.", new SilverPalaceLuckRequest(List.of(stack(null, 0, 5))));
        refused("기간 한정 공연의 지금 횟수는 0~99 사이로 넣어 주세요.", new SilverPalaceLuckRequest(List.of(stack("LIMITED_CHARACTER", 100))));
        refused("기간 한정 독백의 지금 횟수는 0~79 사이로 넣어 주세요.", new SilverPalaceLuckRequest(List.of(stack("LIMITED_WEAPON", -1))));
        refused("기간 한정 공연에서 나온 횟수는 1~100 사이로 넣어 주세요.", new SilverPalaceLuckRequest(List.of(stack("LIMITED_CHARACTER", 0, 101))));
        refused("상설 공연에서 나온 횟수는 1~80 사이로 넣어 주세요.", new SilverPalaceLuckRequest(List.of(stack("STANDARD_CHARACTER", 0, 81))));
        refused("상설 독백에서 나온 횟수는 1~80 사이로 넣어 주세요.", new SilverPalaceLuckRequest(List.of(stack("STANDARD_WEAPON", 0, 0))));
        refused("상설 독백에서 나온 횟수는 1~80 사이로 넣어 주세요.", new SilverPalaceLuckRequest(List.of(stack("STANDARD_WEAPON", 0, 5, null))));
        Integer[] tooMany = Collections.nCopies(SilverPalaceLuck.MAX_PICKUPS + 1, 50).toArray(Integer[]::new);
        refused("상설 공연 기록은 100개까지 넣을 수 있어요.", new SilverPalaceLuckRequest(List.of(stack("STANDARD_CHARACTER", 0, tooMany))));
    }
}
