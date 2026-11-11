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
import io.github.mb8019.warpluck.game.BannerType;
import io.github.mb8019.warpluck.game.Game;
import io.github.mb8019.warpluck.gacha.GachaRecord;

class PityAnalyzerTest {

    private final PityAnalyzer analyzer = new PityAnalyzer(TestFixtures.standardPool());

    /** 10회째 픽업(승리) → 80회째 상시(픽뚫) → 75회째 픽업(확정) → 20회 진행 중 */
    private static List<GachaRecord> characterEventHistory() {
        List<GachaRecord> records = new ArrayList<>();
        long n = 0;
        n = appendSegment(records, n, 10, FEATURED_CHARACTER);
        n = appendSegment(records, n, 80, STANDARD_CHARACTER);
        n = appendSegment(records, n, 75, FEATURED_CHARACTER);
        for (int i = 0; i < 20; i++) {
            records.add(pull(++n, "11", "20000", 3));
        }
        return records;
    }

    private static long appendSegment(List<GachaRecord> records, long n, int pity, String fiveStarId) {
        return appendSegment(records, n, pity, fiveStarId, "11");
    }

    private static long appendSegment(List<GachaRecord> records, long n, int pity, String fiveStarId, String gachaType) {
        for (int i = 1; i < pity; i++) {
            records.add(pull(++n, gachaType, i % 10 == 0 ? "1001" : "20000", i % 10 == 0 ? 4 : 3));
        }
        records.add(pull(++n, gachaType, fiveStarId, 5));
        return n;
    }

    @Test
    void wuwaCharacterEventJudgesFiftyFiftyAndWeaponEventDoesNot() {
        // 명조: 캐릭터 이벤트에서 상시 5성(벨리나)이 나오면 픽뚫, 다음은 확정. 80회 천장
        List<GachaRecord> character = new ArrayList<>();
        long n = 0;
        n = appendSegment(character, n, 30, "1503", "1");
        n = appendSegment(character, n, 80, "1404", "1");
        PoolReport report = analyzer.analyze(Game.WUTHERING_WAVES, TestFixtures.banner(Game.WUTHERING_WAVES, "CHARACTER_EVENT"), character, true);

        assertThat(report.fiveStars()).extracting(FiveStarPull::outcome).containsExactly(Outcome.LOST, Outcome.GUARANTEED);
        assertThat(report.hardPity()).isEqualTo(80);
        assertThat(report.luck()).isNotNull();

        List<GachaRecord> weapon = new ArrayList<>();
        appendSegment(weapon, 0, 40, "21020015", "2");
        PoolReport weaponReport = analyzer.analyze(Game.WUTHERING_WAVES, TestFixtures.banner(Game.WUTHERING_WAVES, "WEAPON_EVENT"), weapon, true);

        // 무기 이벤트는 늘 픽업 무기라 판정하지 않는다
        assertThat(weaponReport.fiftyFifty()).isNull();
        assertThat(weaponReport.guaranteed()).isNull();
        assertThat(weaponReport.luck()).isNotNull();
    }

    @Test
    void wuwaCollabTuningIsItsOwnBannerWithFiftyFifty() {
        // 명조 콜라보 튜닝(10·11)은 이벤트 튜닝과 따로 센다. 공명자는 상시 5성이 나오면 픽뚫, 무기는 늘 픽업
        assertThat(Game.WUTHERING_WAVES.bannerOf("10")).map(BannerType::key).contains("COLLAB_CHARACTER");
        assertThat(Game.WUTHERING_WAVES.bannerOf("11")).map(BannerType::key).contains("COLLAB_WEAPON");
        List<GachaRecord> collab = new ArrayList<>();
        long n = 0;
        n = appendSegment(collab, n, 20, "1511", "10");
        n = appendSegment(collab, n, 75, "1503", "10");
        n = appendSegment(collab, n, 60, "1511", "10");
        PoolReport report = analyzer.analyze(Game.WUTHERING_WAVES, TestFixtures.banner(Game.WUTHERING_WAVES, "COLLAB_CHARACTER"), collab, true);

        assertThat(report.fiveStars()).extracting(FiveStarPull::outcome).containsExactly(Outcome.WON, Outcome.LOST, Outcome.GUARANTEED);
        assertThat(report.fiftyFifty().played()).isEqualTo(2);
        assertThat(report.luck()).isNotNull();

        List<GachaRecord> weapon = new ArrayList<>();
        appendSegment(weapon, 0, 50, "21010016", "11");
        PoolReport weaponReport = analyzer.analyze(Game.WUTHERING_WAVES, TestFixtures.banner(Game.WUTHERING_WAVES, "COLLAB_WEAPON"), weapon, true);
        assertThat(weaponReport.fiftyFifty()).isNull();
        assertThat(weaponReport.luck()).isNotNull();
    }

    @Test
    void fullHistoryCountsEverySegment() {
        PoolReport report = analyzer.analyze(Game.STAR_RAIL, TestFixtures.banner(Game.STAR_RAIL, "CHARACTER_EVENT"), characterEventHistory(), true);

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
        // 스타레일 캐릭터 워프의 픽업 확률은 공지 기준 56.25%라서, 2전 1승은 평균보다 조금 아래다
        assertThat(report.fiftyFifty().winRate()).isEqualTo(0.5625);
        assertThat(report.fiftyFifty().topPercent()).isEqualTo(56.3);
    }

    @Test
    void truncatedHistoryExcludesFirstSegmentAndUnknownOutcome() {
        PoolReport report = analyzer.analyze(Game.STAR_RAIL, TestFixtures.banner(Game.STAR_RAIL, "CHARACTER_EVENT"), characterEventHistory(), false);

        assertThat(report.fiveStars()).extracting(FiveStarPull::outcome)
                .containsExactly(Outcome.UNKNOWN, Outcome.LOST, Outcome.GUARANTEED);
        assertThat(report.fiveStars()).extracting(FiveStarPull::counted).containsExactly(false, true, true);
        assertThat(report.excludedPulls()).isEqualTo(10);
        assertThat(report.luck().fiveStarCount()).isEqualTo(2);
        assertThat(report.luck().completedPulls()).isEqualTo(155);
        // 진행 중인 20회도 포함하고, 시작점을 모르는 첫 구간(10회)은 뺀다
        assertThat(report.luck().pulls()).isEqualTo(175);
        // 첫 5성 다음부터는 확정 여부를 아므로 그 뒤의 픽뚫은 1전 0승으로 센다
        assertThat(report.fiftyFifty().played()).isEqualTo(1);
        assertThat(report.fiftyFifty().won()).isZero();
    }

    @Test
    void scoresLongDroughtEvenWithoutFiveStar() {
        List<GachaRecord> records = new ArrayList<>();
        for (int i = 1; i <= 80; i++) {
            records.add(pull(i, "11", "20000", 3));
        }

        PoolReport report = analyzer.analyze(Game.STAR_RAIL, TestFixtures.banner(Game.STAR_RAIL, "CHARACTER_EVENT"), records, true);

        assertThat(report.luck().fiveStarCount()).isZero();
        assertThat(report.luck().averagePity()).isNull();
        assertThat(report.luck().topPercent()).isGreaterThan(80.0);
    }

    @Test
    void invitationCandidateIsUnknownUnlessGuaranteed() {
        PityAnalyzer real = new PityAnalyzer(new io.github.mb8019.warpluck.game.StandardPool(new io.github.mb8019.warpluck.config.WarpLuckProperties(
                java.util.Map.of("starrail", List.of(
                        new io.github.mb8019.warpluck.config.WarpLuckProperties.StandardItem("1003", io.github.mb8019.warpluck.game.ItemKind.CHARACTER, List.of("히메코"), null, false, null),
                        new io.github.mb8019.warpluck.config.WarpLuckProperties.StandardItem("1205", io.github.mb8019.warpluck.game.ItemKind.CHARACTER, List.of("블레이드"), java.time.LocalDate.of(2025, 4, 9), true, null))),
                TestFixtures.properties().hoyo(), TestFixtures.properties().kuro(), TestFixtures.properties().ai(),
                TestFixtures.properties().enka())));
        List<GachaRecord> records = new ArrayList<>();
        long n = 0;
        n = appendSegment(records, n, 30, FEATURED_CHARACTER);  // 승리
        n = appendSegment(records, n, 30, "1205");               // 초대 후보: 픽뚫인지 복각인지 모름
        n = appendSegment(records, n, 30, FEATURED_CHARACTER);  // 확정 여부를 모르니 판정 불가
        n = appendSegment(records, n, 30, STANDARD_CHARACTER);  // 상시: 확실한 픽뚫
        appendSegment(records, n, 30, "1205");                  // 픽뚫 다음이라 확정 픽업

        PoolReport report = real.analyze(Game.STAR_RAIL, TestFixtures.banner(Game.STAR_RAIL, "CHARACTER_EVENT"), records, true);

        assertThat(report.fiveStars()).extracting(FiveStarPull::outcome).containsExactly(
                Outcome.WON, Outcome.UNKNOWN, Outcome.UNKNOWN, Outcome.LOST, Outcome.GUARANTEED);
        assertThat(report.fiftyFifty().played()).isEqualTo(2);
        assertThat(report.fiftyFifty().won()).isEqualTo(1);
    }

    @Test
    void zenlessCountsRankFourAsTop() {
        List<GachaRecord> records = List.of(
                pull(1, "2", "20000", 2), pull(2, "2", "1001", 3), pull(3, "2", "1181", 4));

        PoolReport report = analyzer.analyze(Game.ZZZ, TestFixtures.banner(Game.ZZZ, "AGENT_EVENT"), records, true);

        assertThat(report.fiveStars()).extracting(FiveStarPull::pity).containsExactly(3);
        assertThat(report.fourStarCount()).isEqualTo(1);
        assertThat(report.fiveStars()).extracting(FiveStarPull::outcome).containsExactly(Outcome.LOST);
    }

    @Test
    void zenlessRescreeningCountsPityButDoesNotJudgeFeatured() {
        // 독점 재개봉은 고른 에이전트를 기록으로 알 수 없고 첫 S급은 확정이라 픽업 판정을 하지 않는다 (상시 S급이 나와도 픽뚫로 보지 않는다)
        List<GachaRecord> records = new ArrayList<>();
        for (int i = 1; i < 60; i++) {
            records.add(pull(i, "102", "20000", i % 10 == 0 ? 3 : 2));
        }
        records.add(pull(60, "102", "1181", 4));
        records.add(pull(61, "102", "20000", 2));

        PoolReport report = analyzer.analyze(Game.ZZZ, TestFixtures.banner(Game.ZZZ, "AGENT_RESCREENING"), records, true);

        assertThat(report.label()).isEqualTo("독점 재개봉");
        assertThat(report.fiveStars()).extracting(FiveStarPull::pity).containsExactly(60);
        assertThat(report.fiveStars()).extracting(FiveStarPull::outcome).containsExactly(Outcome.NONE);
        assertThat(report.fiftyFifty()).isNull();
        assertThat(report.guaranteed()).isNull();
        assertThat(report.currentPity()).isEqualTo(1);
    }

    @Test
    void genshinDetectsLossByNameAndKeepsBannerTwoInSamePity() {
        List<GachaRecord> records = new ArrayList<>();
        for (int i = 1; i < 40; i++) {
            records.add(pull(i, i % 2 == 0 ? "301" : "400", "", 3));
        }
        records.add(new GachaRecord(Long.toString(1_700_000_000_000_000_040L), "812345678", "400", "0", "", "다이루크",
                "캐릭터", 5, "2026-05-01 12:00:00"));

        PoolReport report = analyzer.analyze(Game.GENSHIN, TestFixtures.banner(Game.GENSHIN, "CHARACTER_EVENT"),
                records, true);

        assertThat(report.fiveStars()).extracting(FiveStarPull::pity).containsExactly(40);
        assertThat(report.fiveStars()).extracting(FiveStarPull::outcome).containsExactly(Outcome.LOST);
        assertThat(report.guaranteed()).isTrue();
    }

    @Test
    void sortsByIdRegardlessOfInputOrder() {
        List<GachaRecord> shuffled = new ArrayList<>(characterEventHistory());
        Collections.shuffle(shuffled, new java.util.Random(7));

        PoolReport report = analyzer.analyze(Game.STAR_RAIL, TestFixtures.banner(Game.STAR_RAIL, "CHARACTER_EVENT"), shuffled, true);

        assertThat(report.fiveStars()).extracting(FiveStarPull::pity).containsExactly(10, 80, 75);
    }

    @Test
    void lossLeavesNextFiveStarGuaranteed() {
        List<GachaRecord> records = new ArrayList<>();
        appendSegment(records, 0, 70, STANDARD_CHARACTER);

        PoolReport report = analyzer.analyze(Game.STAR_RAIL, TestFixtures.banner(Game.STAR_RAIL, "CHARACTER_EVENT"), records, false);

        assertThat(report.guaranteed()).isTrue();
    }

    @Test
    void standardPoolHasNoFeaturedJudgement() {
        List<GachaRecord> records = List.of(pull(1, "1", STANDARD_CHARACTER, 5), pull(2, "1", "20000", 3));

        PoolReport report = analyzer.analyze(Game.STAR_RAIL, TestFixtures.banner(Game.STAR_RAIL, "STANDARD"), records, true);

        assertThat(report.fiveStars()).extracting(FiveStarPull::outcome).containsExactly(Outcome.NONE);
        assertThat(report.guaranteed()).isNull();
        assertThat(report.fiftyFifty()).isNull();
        assertThat(report.luck().fiveStarCount()).isEqualTo(1);
    }

    @Test
    void departureIsNotScored() {
        List<GachaRecord> records = List.of(pull(1, "2", STANDARD_CHARACTER, 5));

        assertThat(analyzer.analyze(Game.STAR_RAIL, TestFixtures.banner(Game.STAR_RAIL, "DEPARTURE"), records, true).luck()).isNull();
    }

    @Test
    void departureNeverReportsExcludedPulls() {
        List<GachaRecord> records = List.of(pull(1, "2", "20000", 3), pull(2, "2", STANDARD_CHARACTER, 5));

        PoolReport report = analyzer.analyze(Game.STAR_RAIL, TestFixtures.banner(Game.STAR_RAIL, "DEPARTURE"), records, false);

        assertThat(report.excludedPulls()).isZero();
        assertThat(report.fiveStars()).extracting(FiveStarPull::counted).containsExactly(true);
        assertThat(report.hardPity()).isEqualTo(50);
    }

    @Test
    void pityWithoutAnyFiveStarIsALowerBoundWhenHistoryIsTruncated() {
        List<GachaRecord> records = List.of(pull(1, "11", "20000", 3), pull(2, "11", "20000", 3));

        PoolReport report = analyzer.analyze(Game.STAR_RAIL, TestFixtures.banner(Game.STAR_RAIL, "CHARACTER_EVENT"), records, false);

        assertThat(report.currentPity()).isEqualTo(2);
        assertThat(report.currentPityExact()).isFalse();
        assertThat(report.luck()).isNull();
        assertThat(report.guaranteed()).isNull();
    }

    @Test
    void lossBeforeTheStateIsKnownIsNotCountedAsFiftyFifty() {
        List<GachaRecord> records = new ArrayList<>();
        long n = 0;
        n = appendSegment(records, n, 30, STANDARD_CHARACTER);  // 시작 상태를 모름: 픽뚫은 확실하지만 50/50 집계에서 뺀다
        appendSegment(records, n, 40, FEATURED_CHARACTER);      // 픽뚫 다음이라 확정

        PoolReport report = analyzer.analyze(Game.STAR_RAIL, TestFixtures.banner(Game.STAR_RAIL, "CHARACTER_EVENT"), records, false);

        assertThat(report.fiveStars()).extracting(FiveStarPull::outcome).containsExactly(Outcome.LOST, Outcome.GUARANTEED);
        // 모르는 상태에서 진 것만 세고 이긴 것(확정과 구분 불가)은 못 세면 패배 쪽으로 치우친다
        assertThat(report.fiftyFifty()).isNull();
    }

    @Test
    void gapMakesTheSegmentAcrossItUnknown() {
        List<GachaRecord> records = new ArrayList<>();
        long n = appendSegment(records, 0, 10, FEATURED_CHARACTER);  // 승리
        for (int i = 0; i < 15; i++) {
            records.add(pull(++n, "11", "20000", 3));
        }
        String gapId = pull(n + 1, "11", "20000", 3).id();            // 이 앞에서 기록이 끊겼다
        n = appendSegment(records, n, 30, STANDARD_CHARACTER);       // 끊긴 구간에 걸친 픽뚫: 길이도 50/50 상태도 모름
        n = appendSegment(records, n, 40, FEATURED_CHARACTER);       // 픽뚫 다음이라 확정
        for (int i = 0; i < 7; i++) {
            records.add(pull(++n, "11", "20000", 3));
        }

        PoolReport report = analyzer.analyze(Game.STAR_RAIL, TestFixtures.banner(Game.STAR_RAIL, "CHARACTER_EVENT"), records, true,
                java.util.Set.of(gapId));

        assertThat(report.gaps()).isEqualTo(1);
        assertThat(report.fiveStars()).extracting(FiveStarPull::outcome).containsExactly(Outcome.WON, Outcome.LOST, Outcome.GUARANTEED);
        assertThat(report.fiveStars()).extracting(FiveStarPull::counted).containsExactly(true, false, true);
        assertThat(report.excludedPulls()).isEqualTo(45);
        assertThat(report.luck().fiveStarCount()).isEqualTo(2);
        assertThat(report.luck().completedPulls()).isEqualTo(50);
        assertThat(report.luck().pulls()).isEqualTo(57);
        assertThat(report.currentPityExact()).isTrue();
        assertThat(report.fiftyFifty().played()).isEqualTo(1);
        assertThat(report.fiftyFifty().won()).isEqualTo(1);
    }

    @Test
    void gapWithoutLaterFiveStarLeavesCurrentPityUnknown() {
        List<GachaRecord> records = new ArrayList<>();
        long n = appendSegment(records, 0, 20, FEATURED_CHARACTER);
        for (int i = 0; i < 10; i++) {
            records.add(pull(++n, "11", "20000", 3));
        }
        String gapId = pull(n + 1, "11", "20000", 3).id();
        for (int i = 0; i < 30; i++) {
            records.add(pull(++n, "11", "20000", 3));
        }

        PoolReport report = analyzer.analyze(Game.STAR_RAIL, TestFixtures.banner(Game.STAR_RAIL, "CHARACTER_EVENT"), records, true,
                java.util.Set.of(gapId));

        assertThat(report.currentPity()).isEqualTo(40);
        assertThat(report.currentPityExact()).isFalse();
        assertThat(report.guaranteed()).isNull();
        // 끊긴 뒤로는 길이를 모르니 끊기기 전에 끝난 구간만 센다
        assertThat(report.luck().fiveStarCount()).isEqualTo(1);
        assertThat(report.luck().pulls()).isEqualTo(20);
    }

    @Test
    void segmentLongerThanHardPityIsTreatedAsMissingRecords() {
        List<GachaRecord> records = new ArrayList<>();
        long n = appendSegment(records, 0, 20, FEATURED_CHARACTER);   // 승리
        n = appendSegment(records, n, 95, STANDARD_CHARACTER);        // 천장(90)보다 길다: 사이 기록이 빠졌다
        appendSegment(records, n, 30, FEATURED_CHARACTER);

        PoolReport report = analyzer.analyze(Game.STAR_RAIL, TestFixtures.banner(Game.STAR_RAIL, "CHARACTER_EVENT"), records, true);

        assertThat(report.gaps()).isEqualTo(1);
        assertThat(report.fiveStars()).extracting(FiveStarPull::counted).containsExactly(true, false, true);
        assertThat(report.excludedPulls()).isEqualTo(95);
        // 빠진 구간의 픽뚫은 확실하지만, 그 전 상태를 몰라서 50/50 집계에는 넣지 않는다
        assertThat(report.fiveStars()).extracting(FiveStarPull::outcome).containsExactly(Outcome.WON, Outcome.LOST, Outcome.GUARANTEED);
        assertThat(report.fiftyFifty().played()).isEqualTo(1);
    }
    @Test
    void historyListsTopAndSecondRankInOrderWithTheirOwnPity() {
        PoolReport report = analyzer.analyze(Game.STAR_RAIL, TestFixtures.banner(Game.STAR_RAIL, "CHARACTER_EVENT"), characterEventHistory(), true);

        // 5성 3개 + 4성 14개. 3성은 개수만 센다
        assertThat(report.history()).hasSize(17);
        assertThat(report.history()).extracting(HistoryPull::rank)
                .containsExactly(5, 4, 4, 4, 4, 4, 4, 4, 5, 4, 4, 4, 4, 4, 4, 4, 5);
        // 4성은 마지막 4성 이후로 세고, 사이에 나온 5성(90번째)도 그 횟수에 들어간다
        assertThat(report.history()).extracting(HistoryPull::pity)
                .containsExactly(10, 20, 10, 10, 10, 10, 10, 10, 80, 20, 10, 10, 10, 10, 10, 10, 75);
        assertThat(report.history()).allMatch(HistoryPull::pityExact);
        assertThat(report.history()).filteredOn(pull -> pull.rank() == 5).extracting(HistoryPull::outcome)
                .containsExactly(Outcome.WON, Outcome.LOST, Outcome.GUARANTEED);
        assertThat(report.history()).filteredOn(pull -> pull.rank() == 4).extracting(HistoryPull::outcome).containsOnlyNulls();
        assertThat(report.history().getFirst().name()).isEqualTo("아이템 " + FEATURED_CHARACTER);
        assertThat(report.history().getFirst().itemType()).isEqualTo("캐릭터");
    }

    @Test
    void historyPityBeforeTheFirstKnownPullIsALowerBound() {
        PoolReport report = analyzer.analyze(Game.STAR_RAIL, TestFixtures.banner(Game.STAR_RAIL, "CHARACTER_EVENT"), characterEventHistory(), false);

        // 기록 시작 전 횟수를 모르는 첫 5성과 첫 4성만 "이상"이다
        assertThat(report.history()).extracting(HistoryPull::pityExact)
                .containsExactly(false, false, true, true, true, true, true, true, true, true, true, true, true, true, true, true, true);
    }

    @Test
    void historyPityAcrossAGapIsALowerBound() {
        List<GachaRecord> records = new ArrayList<>();
        long n = appendSegment(records, 0, 10, FEATURED_CHARACTER);
        for (int i = 0; i < 15; i++) {
            records.add(pull(++n, "11", "20000", 3));
        }
        String gapId = pull(n + 1, "11", "20000", 3).id();
        n = appendSegment(records, n, 30, STANDARD_CHARACTER);
        appendSegment(records, n, 40, FEATURED_CHARACTER);

        PoolReport report = analyzer.analyze(Game.STAR_RAIL, TestFixtures.banner(Game.STAR_RAIL, "CHARACTER_EVENT"), records, true,
                java.util.Set.of(gapId));

        assertThat(report.history()).extracting(HistoryPull::rank).containsExactly(5, 4, 4, 5, 4, 4, 4, 5);
        assertThat(report.history()).extracting(HistoryPull::pity).containsExactly(10, 35, 10, 45, 20, 10, 10, 40);
        assertThat(report.history()).extracting(HistoryPull::pityExact)
                .containsExactly(true, false, true, false, true, true, true, true);
    }

    @Test
    void historyPityInsideASegmentLongerThanHardPityIsNotExact() {
        List<GachaRecord> records = new ArrayList<>();
        long n = appendSegment(records, 0, 20, FEATURED_CHARACTER);
        n = appendSegment(records, n, 95, STANDARD_CHARACTER);
        appendSegment(records, n, 30, FEATURED_CHARACTER);

        PoolReport report = analyzer.analyze(Game.STAR_RAIL, TestFixtures.banner(Game.STAR_RAIL, "CHARACTER_EVENT"), records, true);

        List<HistoryPull> history = report.history();
        List<HistoryPull> top = history.stream().filter(pull -> pull.rank() == 5).toList();
        assertThat(top).extracting(HistoryPull::pityExact).containsExactly(true, false, true);
        int firstTop = history.indexOf(top.get(0));
        int longTop = history.indexOf(top.get(1));
        // 빠진 기록이 천장보다 긴 구간 어디에 있었는지 모르므로, 그 구간 안의 4성(10·20·…·90번째)도 정확하지 않다
        assertThat(history.subList(firstTop + 1, longTop)).hasSize(9).allMatch(pull -> pull.rank() == 4 && !pull.pityExact());
        // 그 구간의 마지막 4성부터 세는 5성 뒤 첫 4성도 정확하지 않고, 그다음부터는 정확하다
        assertThat(history.get(longTop + 1).pityExact()).isFalse();
        assertThat(history.get(longTop + 2).pityExact()).isTrue();
    }

    @Test
    void historyOfPoolWithoutFeaturedHasNoOutcome() {
        List<GachaRecord> records = new ArrayList<>();
        appendSegment(records, 0, 50, STANDARD_CHARACTER);

        PoolReport report = analyzer.analyze(Game.STAR_RAIL, TestFixtures.banner(Game.STAR_RAIL, "STANDARD"), records, true);

        assertThat(report.history()).extracting(HistoryPull::outcome).containsOnlyNulls();
    }
}
