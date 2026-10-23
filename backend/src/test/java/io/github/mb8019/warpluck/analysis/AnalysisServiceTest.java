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
