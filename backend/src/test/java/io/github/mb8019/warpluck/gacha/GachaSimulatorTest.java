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

import io.github.mb8019.warpluck.gacha.GachaSimulator.SampleItem;
import io.github.mb8019.warpluck.game.BannerType;
import io.github.mb8019.warpluck.game.Game;
import io.github.mb8019.warpluck.game.ItemKind;
import io.github.mb8019.warpluck.game.StandardPool;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 샘플 기록이 실제 아이템을 쓰면서도 픽업 판정이 어긋나지 않는지, 그 아이템의 아이콘이 있는지 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {"warpluck.ai.api-key=", "warpluck.enka.enabled=false"})
class GachaSimulatorTest {

    @Autowired
    private StandardPool standardPool;

    @Autowired
    private GachaSimulator simulator;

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
}
