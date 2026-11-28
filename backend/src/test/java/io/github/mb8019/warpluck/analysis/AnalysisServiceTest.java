package io.github.mb8019.warpluck.analysis;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import io.github.mb8019.warpluck.TestFixtures;
import io.github.mb8019.warpluck.luck.BannerModel;
import io.github.mb8019.warpluck.luck.LuckCalculator;
import io.github.mb8019.warpluck.luck.LuckCalculator.WeightedScore;
import io.github.mb8019.warpluck.gacha.GachaRecord;
import io.github.mb8019.warpluck.gacha.GachaSimulator;
import io.github.mb8019.warpluck.game.BannerType;
import io.github.mb8019.warpluck.game.Game;

class AnalysisServiceTest {

    private final AnalysisService service = new AnalysisService(new PityAnalyzer(TestFixtures.standardPool()));
    private final GachaSimulator simulator = new GachaSimulator(TestFixtures.standardPool());

    @ParameterizedTest
    @EnumSource(Game.class)
    void reportsEveryBannerAndCombinesScoredOnes(Game game) {
        AnalysisReport report = service.analyze(game, simulator.simulate(game, 1L), true);

        assertThat(report.game()).isEqualTo(game.slug());
        assertThat(report.pools()).extracting(PoolReport::banner)
                .containsExactlyElementsOf(game.banners().stream().map(BannerType::key).toList());
        int scoredFiveStars = report.pools().stream()
                .filter(pool -> pool.luck() != null)
                .mapToInt(pool -> pool.luck().fiveStarCount())
                .sum();
        assertThat(report.overall().fiveStarCount()).isEqualTo(scoredFiveStars);
        assertThat(report.overall().topPercent()).isBetween(0.0, 100.0);
        List<String> unscored = game.banners().stream().filter(banner -> !banner.scored()).map(BannerType::label).toList();
        assertThat(report.summary().pools()).extracting(LuckSummary.PoolSummary::banner)
                .noneMatch(unscored::contains);
        assertThat(report.summary().game()).isEqualTo(game.label());
        assertThat(report.uid()).isEqualTo("80****001");
    }

    @ParameterizedTest
    @EnumSource(Game.class)
    void monthsCountEveryPullOnceInTimeOrder(Game game) {
        List<GachaRecord> records = simulator.simulate(game, 3L);
        AnalysisReport report = service.analyze(game, records, true);

        // 달마다 센 횟수를 모두 더하면 분석한 기록 수와 같다 (가장 낮은 등급까지 센다)
        assertThat(report.months().stream().mapToInt(MonthStat::pulls).sum()).isEqualTo(report.recordCount());
        assertThat(report.months()).extracting(MonthStat::month).isSorted().doesNotHaveDuplicates()
                .allMatch(month -> month.matches("\\d{4}-\\d{2}"));
        // 최고 등급·그 아래 등급 수는 배너별 기록과 맞는다
        assertThat(report.months().stream().mapToInt(MonthStat::topCount).sum())
                .isEqualTo(report.pools().stream().mapToInt(pool -> pool.fiveStars().size()).sum());
        assertThat(report.months().stream().mapToInt(MonthStat::secondCount).sum())
                .isEqualTo(report.pools().stream().mapToInt(PoolReport::fourStarCount).sum());
        // 배너별 횟수: 달 안에서 더하면 그 달의 횟수, 배너로 더하면 그 배너의 횟수
        assertThat(report.months()).allSatisfy(month ->
                assertThat(month.byBanner().values().stream().mapToInt(Integer::intValue).sum()).isEqualTo(month.pulls()));
        for (PoolReport pool : report.pools()) {
            assertThat(report.months().stream().mapToInt(month -> month.byBanner().getOrDefault(pool.banner(), 0)).sum())
                    .isEqualTo(pool.totalPulls());
        }
    }

    /** 가져온 파일에 앞날의 날짜가 섞여 있어도 달별 통계가 그 달까지 늘어지지 않는다 (기록 자체는 그대로 센다) */
    @Test
    void monthsFarInTheFutureAreNotCounted() {
        List<GachaRecord> records = new java.util.ArrayList<>(simulator.simulate(Game.STAR_RAIL, 3L));
        GachaRecord any = records.getFirst();
        records.add(new GachaRecord("1999999999999999999", any.uid(), any.gachaType(), any.gachaId(), any.itemId(), any.name(), any.itemType(),
                any.rank(), "2099-01-01 00:00:00"));
        AnalysisReport report = service.analyze(Game.STAR_RAIL, records, true);

        assertThat(report.recordCount()).isEqualTo(records.size());
        assertThat(report.months()).extracting(MonthStat::month).doesNotContain("2099-01").allMatch(month -> month.compareTo("2027-12") <= 0);
        assertThat(report.months().stream().mapToInt(MonthStat::pulls).sum()).isEqualTo(records.size() - 1);
    }

    @Test
    void monthIsReadFromTheRecordTimeAndOddTimesAreLeftOut() {
        assertThat(AnalysisService.monthOf("2026-11-27 12:01:00")).isEqualTo("2026-11");
        assertThat(AnalysisService.monthOf("2026-01-01 00:00:00")).isEqualTo("2026-01");
        assertThat(AnalysisService.monthOf("2026-13-01 00:00:00")).isNull();
        assertThat(AnalysisService.monthOf("2026/11/27")).isNull();
        assertThat(AnalysisService.monthOf("2026-1")).isNull();
        assertThat(AnalysisService.monthOf("")).isNull();
        assertThat(AnalysisService.monthOf(null)).isNull();

        // 시각이 이상한 기록은 달 통계에서만 빠지고 분석에는 들어간다
        List<GachaRecord> records = new ArrayList<>(simulator.simulate(Game.STAR_RAIL, 5L));
        GachaRecord first = records.get(0);
        records.set(0, new GachaRecord(first.id(), first.uid(), first.gachaType(), first.gachaId(), first.itemId(), first.name(), first.itemType(),
                first.rank(), "not a time"));
        AnalysisReport report = service.analyze(Game.STAR_RAIL, records, true);
        assertThat(report.months().stream().mapToInt(MonthStat::pulls).sum()).isEqualTo(report.recordCount() - 1);
    }

    @ParameterizedTest
    @EnumSource(Game.class)
    void overallPercentileOfSimulatedPlayersIsNotBiased(Game game) {
        double sum = 0;
        int players = 300;
        for (long seed = 0; seed < players; seed++) {
            sum += service.analyze(game, simulator.simulate(game, seed), true).overall().topPercent();
        }
        // 고르게 퍼져 있다면 평균이 50 근처 (표준오차 약 1.7)
        assertThat(sum / players).isBetween(45.0, 55.0);
    }

    @Test
    void overallCombinesUnroundedPercentiles() {
        // 2회, 2회 만에 5성 두 개: 반올림하면 0.0%가 되는 극단값
        List<GachaRecord> character = List.of(
                TestFixtures.pull(1, "11", "20000", 3), TestFixtures.pull(2, "11", "1302", 5),
                TestFixtures.pull(3, "11", "20000", 3), TestFixtures.pull(4, "11", "1302", 5));
        List<GachaRecord> standard = new ArrayList<>();
        for (int i = 1; i < 62; i++) {
            standard.add(TestFixtures.pull(100 + i, "1", "20000", 3));
        }
        standard.add(TestFixtures.pull(162, "1", "1003", 5));
        LuckCalculator.Rank characterRank = LuckCalculator.pityRank(BannerModel.CHARACTER, 2, 4, 4);
        LuckCalculator.Rank standardRank = LuckCalculator.pityRank(BannerModel.CHARACTER, 1, 62, 62);
        assertThat(characterRank.topPercent()).isLessThan(0.05);

        List<GachaRecord> records = new ArrayList<>(character);
        records.addAll(standard);
        AnalysisReport report = service.analyze(Game.STAR_RAIL, records, true);

        double expected = LuckCalculator.combinedTopPercent(List.of(
                new WeightedScore(LuckCalculator.bannerScore(BannerModel.CHARACTER, characterRank, 4), Math.sqrt(4)),
                new WeightedScore(LuckCalculator.bannerScore(BannerModel.CHARACTER, standardRank, 62), Math.sqrt(62))));
        assertThat(report.overall().topPercent()).isEqualTo(Math.round(expected * 10) / 10.0);
    }

    @ParameterizedTest
    @EnumSource(Game.class)
    void separatesOverallWithoutStandardBanner(Game game) {
        // 상시 배너를 뺀 종합은 상시 배너 기록을 아예 빼고 분석한 것과 같아야 한다 (명조는 캐릭터·무기 상시 둘 다 뺀다)
        List<GachaRecord> records = simulator.simulate(game, 7L);
        List<BannerType> standard = game.banners().stream().filter(BannerType::standard).toList();
        List<GachaRecord> withoutStandardRecords = records.stream()
                .filter(record -> standard.stream().noneMatch(banner -> banner.recordTypes().contains(record.gachaType())))
                .toList();

        AnalysisReport report = service.analyze(game, records, true);
        AnalysisReport limitedOnly = service.analyze(game, withoutStandardRecords, true);

        assertThat(report.pools()).filteredOn(pool -> pool.banner().equals("STANDARD")).singleElement()
                .satisfies(pool -> assertThat(pool.luck()).isNotNull());
        assertThat(report.overallWithoutStandard()).isEqualTo(limitedOnly.overall());
        assertThat(report.overallWithoutStandard().fiveStarCount())
                .isEqualTo(report.overall().fiveStarCount() - report.pools().stream()
                        .filter(pool -> pool.banner().startsWith("STANDARD") && pool.luck() != null)
                        .mapToInt(pool -> pool.luck().fiveStarCount()).sum());
    }

    @Test
    void overallWithoutStandardIsNullWhenOnlyStandardWasPulled() {
        List<GachaRecord> records = new ArrayList<>();
        for (int i = 1; i <= 80; i++) {
            records.add(TestFixtures.pull(i, "1", "20000", i == 80 ? 5 : 3));
        }

        AnalysisReport report = service.analyze(Game.STAR_RAIL, records, true);

        assertThat(report.overall()).isNotNull();
        assertThat(report.overallWithoutStandard()).isNull();
    }

    @Test
    void onlyTheStandardBannerOfEachGameIsStandard() {
        for (Game game : Game.values()) {
            // 명조는 상시 튜닝이 캐릭터·무기 두 가지다
            String[] expected = game == Game.WUTHERING_WAVES ? new String[] {"STANDARD", "STANDARD_WEAPON"} : new String[] {"STANDARD"};
            assertThat(game.banners()).filteredOn(BannerType::standard).extracting(BannerType::key).containsExactly(expected);
        }
    }

    @Test
    void ignoresUnsupportedBanners() {
        List<GachaRecord> records = List.of(
                TestFixtures.pull(1, "11", "20000", 3),
                TestFixtures.pull(2, "12", "20000", 3),
                TestFixtures.pull(3, "99", "20000", 3));

        AnalysisReport report = service.analyze(Game.STAR_RAIL, records, true);

        assertThat(report.recordCount()).isEqualTo(2);
    }

    @Test
    void masksUid() {
        assertThat(AnalysisService.maskUid("812345678")).isEqualTo("81****678");
        assertThat(AnalysisService.maskUid("1234")).isEqualTo("****");
    }

    @Test
    void highlightNamesFitTheCommentLimitEvenWithEmoji() {
        String emojis = "🎉".repeat(30);
        List<GachaRecord> records = new ArrayList<>();
        for (int i = 1; i < 40; i++) {
            records.add(TestFixtures.pull(i, "11", "20000", 3));
        }
        records.add(new GachaRecord(Long.toString(1_700_000_000_000_000_000L + 40), "812345678", "11", "2001", "1302", emojis, "캐릭터", 5,
                "2026-05-01 12:00:00"));

        AnalysisReport report = service.analyze(Game.STAR_RAIL, records, true);

        String name = report.summary().pools().getFirst().luckiest().name();
        assertThat(name.length()).isLessThanOrEqualTo(40);
        assertThat(Character.isHighSurrogate(name.charAt(name.length() - 1))).isFalse();
    }
}
