package io.github.mb8019.warpluck.analysis;

import static io.github.mb8019.warpluck.TestFixtures.FEATURED_CHARACTER;
import static io.github.mb8019.warpluck.TestFixtures.STANDARD_CHARACTER;
import static io.github.mb8019.warpluck.TestFixtures.pull;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;

import io.github.mb8019.warpluck.TestFixtures;
import io.github.mb8019.warpluck.warp.GachaPool;
import io.github.mb8019.warpluck.warp.WarpRecord;

class PityAnalyzerTest {

    private final PityAnalyzer analyzer = new PityAnalyzer(TestFixtures.properties());

    /** 10회째 픽업(승리) → 80회째 상시(픽뚫) → 75회째 픽업(확정) → 20회 진행 중 */
    private static List<WarpRecord> characterEventHistory() {
        List<WarpRecord> records = new ArrayList<>();
        long n = 0;
        n = appendSegment(records, n, 10, FEATURED_CHARACTER);
        n = appendSegment(records, n, 80, STANDARD_CHARACTER);
        n = appendSegment(records, n, 75, FEATURED_CHARACTER);
        for (int i = 0; i < 20; i++) {
            records.add(pull(++n, "11", "20000", 3));
        }
        return records;
    }

    private static long appendSegment(List<WarpRecord> records, long n, int pity, String fiveStarId) {
        for (int i = 1; i < pity; i++) {
            records.add(pull(++n, "11", i % 10 == 0 ? "1001" : "20000", i % 10 == 0 ? 4 : 3));
        }
        records.add(pull(++n, "11", fiveStarId, 5));
        return n;
    }

    @Test
    void fullHistoryCountsEverySegment() {
        PoolReport report = analyzer.analyze(GachaPool.CHARACTER_EVENT, characterEventHistory(), true);

        assertThat(report.totalPulls()).isEqualTo(185);
        assertThat(report.fiveStars()).extracting(FiveStarPull::pity).containsExactly(10, 80, 75);
        assertThat(report.fiveStars()).extracting(FiveStarPull::outcome)
                .containsExactly(Outcome.WON, Outcome.LOST, Outcome.GUARANTEED);
        assertThat(report.currentPity()).isEqualTo(20);
        assertThat(report.currentPityExact()).isTrue();
        assertThat(report.guaranteed()).isFalse();
        assertThat(report.excludedPulls()).isZero();
        assertThat(report.luck().fiveStarCount()).isEqualTo(3);
        assertThat(report.luck().completedPulls()).isEqualTo(165);
        assertThat(report.luck().pulls()).isEqualTo(185);
        assertThat(report.luck().averagePity()).isEqualTo(55.0);
        // 확정 픽업은 50/50 판정이 아니므로 2전 1승
        assertThat(report.fiftyFifty().played()).isEqualTo(2);
        assertThat(report.fiftyFifty().won()).isEqualTo(1);
        assertThat(report.fiftyFifty().topPercent()).isEqualTo(50.0);
    }

    @Test
    void truncatedHistoryExcludesFirstSegmentAndUnknownOutcome() {
        PoolReport report = analyzer.analyze(GachaPool.CHARACTER_EVENT, characterEventHistory(), false);

        assertThat(report.fiveStars()).extracting(FiveStarPull::outcome)
                .containsExactly(Outcome.UNKNOWN, Outcome.LOST, Outcome.GUARANTEED);
        assertThat(report.fiveStars()).extracting(FiveStarPull::counted).containsExactly(false, true, true);
        assertThat(report.excludedPulls()).isEqualTo(10);
        assertThat(report.luck().fiveStarCount()).isEqualTo(2);
        assertThat(report.luck().completedPulls()).isEqualTo(155);
        // 진행 중인 20회도 포함하고, 시작점을 모르는 첫 구간(10회)은 뺀다
        assertThat(report.luck().pulls()).isEqualTo(175);
        // 픽뚫은 시작 상태를 몰라도 확실하므로 1전 0승으로 센다
        assertThat(report.fiftyFifty().played()).isEqualTo(1);
        assertThat(report.fiftyFifty().won()).isZero();
    }

    @Test
    void scoresLongDroughtEvenWithoutFiveStar() {
        List<WarpRecord> records = new ArrayList<>();
        for (int i = 1; i <= 80; i++) {
            records.add(pull(i, "11", "20000", 3));
        }

        PoolReport report = analyzer.analyze(GachaPool.CHARACTER_EVENT, records, true);

        assertThat(report.luck().fiveStarCount()).isZero();
        assertThat(report.luck().averagePity()).isNull();
        assertThat(report.luck().topPercent()).isGreaterThan(80.0);
    }

    @Test
    void sortsByIdRegardlessOfInputOrder() {
        List<WarpRecord> shuffled = new ArrayList<>(characterEventHistory());
        Collections.shuffle(shuffled, new java.util.Random(7));

        PoolReport report = analyzer.analyze(GachaPool.CHARACTER_EVENT, shuffled, true);

        assertThat(report.fiveStars()).extracting(FiveStarPull::pity).containsExactly(10, 80, 75);
    }

    @Test
    void lossLeavesNextFiveStarGuaranteed() {
        List<WarpRecord> records = new ArrayList<>();
        appendSegment(records, 0, 70, STANDARD_CHARACTER);

        PoolReport report = analyzer.analyze(GachaPool.CHARACTER_EVENT, records, false);

        assertThat(report.guaranteed()).isTrue();
    }

    @Test
    void standardPoolHasNoFeaturedJudgement() {
        List<WarpRecord> records = List.of(pull(1, "1", STANDARD_CHARACTER, 5), pull(2, "1", "20000", 3));

        PoolReport report = analyzer.analyze(GachaPool.STANDARD, records, true);

        assertThat(report.fiveStars()).extracting(FiveStarPull::outcome).containsExactly(Outcome.NONE);
        assertThat(report.guaranteed()).isNull();
        assertThat(report.fiftyFifty()).isNull();
        assertThat(report.luck().fiveStarCount()).isEqualTo(1);
    }

    @Test
    void departureIsNotScored() {
        List<WarpRecord> records = List.of(pull(1, "2", STANDARD_CHARACTER, 5));

        assertThat(analyzer.analyze(GachaPool.DEPARTURE, records, true).luck()).isNull();
    }

    @Test
    void departureNeverReportsExcludedPulls() {
        List<WarpRecord> records = List.of(pull(1, "2", "20000", 3), pull(2, "2", STANDARD_CHARACTER, 5));

        PoolReport report = analyzer.analyze(GachaPool.DEPARTURE, records, false);

        assertThat(report.excludedPulls()).isZero();
        assertThat(report.fiveStars()).extracting(FiveStarPull::counted).containsExactly(true);
        assertThat(report.hardPity()).isEqualTo(50);
    }

    @Test
    void pityWithoutAnyFiveStarIsALowerBoundWhenHistoryIsTruncated() {
        List<WarpRecord> records = List.of(pull(1, "11", "20000", 3), pull(2, "11", "20000", 3));

        PoolReport report = analyzer.analyze(GachaPool.CHARACTER_EVENT, records, false);

        assertThat(report.currentPity()).isEqualTo(2);
        assertThat(report.currentPityExact()).isFalse();
        assertThat(report.luck()).isNull();
        assertThat(report.guaranteed()).isNull();
    }
}
