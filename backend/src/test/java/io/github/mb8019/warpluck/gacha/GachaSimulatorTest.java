package io.github.mb8019.warpluck.gacha;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import io.github.mb8019.warpluck.analysis.AnalysisService;
import io.github.mb8019.warpluck.analysis.HistoryPull;
import io.github.mb8019.warpluck.gacha.GachaSimulator.SampleItem;
import io.github.mb8019.warpluck.game.BannerType;
import io.github.mb8019.warpluck.game.Game;
import io.github.mb8019.warpluck.game.ItemKind;
import io.github.mb8019.warpluck.game.StandardPool;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 샘플 기록이 실제 아이템을 쓰면서도 픽업 판정이 어긋나지 않는지, 그 아이템의 아이콘이 있는지 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {"warpluck.ai.api-key=", "warpluck.limbus.enabled=false",
        "warpluck.enka.enabled=false"})
class GachaSimulatorTest {

    @Autowired
    private StandardPool standardPool;

    @Autowired
    private GachaSimulator simulator;

    @Autowired
    private AnalysisService analysisService;

    private static Stream<SampleItem> samples(Game game) {
        return Stream.concat(
                GachaSimulator.FEATURED.getOrDefault(game, java.util.Map.of()).values().stream().flatMap(List::stream),
                GachaSimulator.SECOND_RANK.getOrDefault(game, List.of()).stream());
    }

    @ParameterizedTest
    @EnumSource(Game.class)
    void featuredSamplesAreNeverInTheStandardPool(Game game) {
        GachaSimulator.FEATURED.get(game).values().stream().flatMap(List::stream).forEach(item -> {
            for (String time : List.of("2020-01-01 00:00:00", "2026-04-01 12:00:00", "2030-01-01 00:00:00")) {
                GachaRecord record = new GachaRecord("1", "800000001", "1", "0", item.id(), item.name(), item.type(), game.topRank(), time);
                assertThat(standardPool.match(game, record)).as(item.name()).isEqualTo(StandardPool.Match.NONE);
            }
        });
    }

    @ParameterizedTest
    @EnumSource(Game.class)
    void sampleRecordsUseTheSampleItems(Game game) {
        List<GachaRecord> records = simulator.simulate(game, 7L);
        Set<String> second = new HashSet<>(GachaSimulator.SECOND_RANK.get(game).stream().map(SampleItem::id).toList());
        Set<String> bangboo = game.banners().stream()
                .filter(banner -> banner.itemKind() == ItemKind.BANGBOO)
                .map(BannerType::queryValue)
                .collect(java.util.stream.Collectors.toSet());
        List<GachaRecord> secondRank = records.stream()
                .filter(record -> game.isSecond(record.rank()) && !bangboo.contains(record.gachaType()))
                .toList();
        assertThat(secondRank).isNotEmpty().allMatch(record -> second.contains(record.itemId()));
        Set<String> featured = new HashSet<>(samples(game).map(SampleItem::id).toList());
        assertThat(records).filteredOn(record -> game.isTop(record.rank()) && featured.contains(record.itemId())).isNotEmpty();
        assertThat(records).filteredOn(record -> featured.contains(record.itemId()))
                .allMatch(record -> record.name().startsWith("[샘플] "));
    }

    /** 달별 통계가 볼 만하도록 샘플 기록은 여러 달에 걸치고, 배너 안에서는 시간이 거꾸로 가지 않는다 */
    @ParameterizedTest
    @EnumSource(Game.class)
    void sampleRecordsSpreadOverManyMonthsInOrder(Game game) {
        for (long seed : List.of(1L, 7L, 42L)) {
            List<GachaRecord> records = simulator.simulate(game, seed);
            assertThat(records.stream().map(record -> record.time().substring(0, 7)).distinct().count()).isGreaterThanOrEqualTo(5);
            // 모두 같은 때(2026년 11월)에 끝나고, 그 뒤로는 넘어가지 않는다
            assertThat(records).allMatch(record -> record.time().compareTo("2026-11-15 21:00:00") <= 0);
            assertThat(records.stream().map(GachaRecord::id).distinct().count()).isEqualTo(records.size());
            records.stream().collect(java.util.stream.Collectors.groupingBy(GachaRecord::gachaType)).values().forEach(banner -> {
                assertThat(banner).extracting(GachaRecord::time).isSorted();
                assertThat(banner.getLast().time()).isEqualTo("2026-11-15 21:00:00");
            });
            // 시간만 바꿨을 뿐 뽑기 결과는 같은 씨앗이면 늘 같다
            assertThat(simulator.simulate(game, seed)).isEqualTo(records);
        }
    }

    /** 프론트엔드의 아이콘 목록(tools/icons/build_icons.py로 만든 것)에 샘플 아이템이 다 있어야 기록 화면에 그림이 나온다 */
    @ParameterizedTest
    @EnumSource(Game.class)
    void everySampleItemHasAnIcon(Game game) throws Exception {
        Path index = Path.of("..", "frontend", "public", "icons", game.slug(), "index.json");
        assumeTrue(Files.exists(index), "frontend icons are not in this checkout");
        JsonNode ids = JsonMapper.builder().build().readTree(Files.readString(index)).get("ids");
        Set<String> known = new HashSet<>();
        ids.forEach(id -> known.add(id.asString()));
        assertThat(samples(game).map(SampleItem::id)).allMatch(known::contains);
    }

    /**
     * 게임처럼 4성 보장(10회)은 5성이 나와도 이어진다: 4성 사이 간격은 "10 + 그 사이에 나온 5성 수"를 넘지 않는다.
     * (5성이 보장 차례를 가져가면 4성은 그다음으로 밀린다)
     */
    @ParameterizedTest
    @EnumSource(Game.class)
    void sampleSecondRankGuaranteeCarriesOverTopRankPulls(Game game) {
        for (long seed = 1; seed <= 20; seed++) {
            List<GachaRecord> records = simulator.simulate(game, seed);
            for (String banner : records.stream().map(GachaRecord::gachaType).distinct().toList()) {
                int sinceSecond = 0;
                int topBetween = 0;
                for (GachaRecord record : records.stream().filter(r -> r.gachaType().equals(banner)).sorted(GachaRecord.CHRONOLOGICAL).toList()) {
                    sinceSecond++;
                    if (game.isTop(record.rank())) {
                        topBetween++;
                    } else if (game.isSecond(record.rank())) {
                        assertThat(sinceSecond).as("seed %d banner %s", seed, banner).isLessThanOrEqualTo(10 + topBetween);
                        sinceSecond = 0;
                        topBetween = 0;
                    }
                }
            }
        }
    }

    /** 기록 화면의 4성 횟수가 샘플 기록에서 바로 센 값과 같다 (분석과 샘플이 같은 규칙) */
    @ParameterizedTest
    @EnumSource(Game.class)
    void historySecondRankPityMatchesTheSampleRecords(Game game) {
        List<GachaRecord> records = simulator.simulate(game, 3L);
        List<Integer> fromReport = analysisService.analyze(game, records, true).pools().stream()
                .flatMap(pool -> pool.history().stream())
                .filter(pull -> game.isSecond(pull.rank()))
                .map(HistoryPull::pity)
                .sorted()
                .toList();
        List<Integer> fromRecords = new java.util.ArrayList<>();
        for (String banner : records.stream().map(GachaRecord::gachaType).distinct().toList()) {
            int since = 0;
            for (GachaRecord record : records.stream().filter(r -> r.gachaType().equals(banner)).sorted(GachaRecord.CHRONOLOGICAL).toList()) {
                since++;
                if (game.isSecond(record.rank())) {
                    fromRecords.add(since);
                    since = 0;
                }
            }
        }
        assertThat(fromReport).isEqualTo(fromRecords.stream().sorted().toList());
    }
}
