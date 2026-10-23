package io.github.mb8019.warpluck.game;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.github.mb8019.warpluck.TestFixtures;
import io.github.mb8019.warpluck.config.WarpLuckProperties;
import io.github.mb8019.warpluck.config.WarpLuckProperties.StandardItem;
import io.github.mb8019.warpluck.gacha.GachaRecord;

class StandardPoolTest {

    private final StandardPool pool = new StandardPool(new WarpLuckProperties(
            Map.of("genshin", List.of(
                    new StandardItem("10000069", ItemKind.CHARACTER, List.of("타이나리", "Tighnari"), LocalDate.of(2022, 9, 28), false, null),
                    new StandardItem("15502", ItemKind.EQUIPMENT, List.of("아모스의 활", "Amos' Bow"), null, false, LocalDate.of(2023, 5, 24)))),
            TestFixtures.properties().hoyo(), TestFixtures.properties().kuro(), TestFixtures.properties().ai(),
            TestFixtures.properties().enka()));

    @Test
    void itemBecomesStandardFromItsSinceDate() {
        assertThat(pool.match(Game.GENSHIN, pulledAt("2022-09-26 18:00:00"))).isEqualTo(StandardPool.Match.NONE);
        assertThat(pool.match(Game.GENSHIN, pulledAt("2022-09-28 11:00:00"))).isEqualTo(StandardPool.Match.STANDARD);
    }

    @Test
    void dayBeforeSinceIsAmbiguousBecauseRecordTimesAreServerLocal() {
        // 업데이트는 UTC+8 기준이라 미국 서버(UTC-5)에서는 전날 밤으로 찍힌다
        assertThat(pool.match(Game.GENSHIN, pulledAt("2022-09-27 23:00:00"))).isEqualTo(StandardPool.Match.AMBIGUOUS);
    }

    @Test
    void matchesByNameWhenItemIdIsBlank() {
        GachaRecord byName = new GachaRecord("1", "812345678", "301", "2001", "", " tighnari ", "캐릭터", 5, "2026-01-01 00:00:00");
        assertThat(pool.match(Game.GENSHIN, byName)).isEqualTo(StandardPool.Match.STANDARD);
    }

    @Test
    void onceFeaturedStandardWeaponIsAmbiguousBeforeItsCutoff() {
        GachaRecord early = new GachaRecord("1", "812345678", "302", "2001", "15502", "아모스의 활", "무기", 5, "2020-09-29 10:00:00");
        GachaRecord late = new GachaRecord("2", "812345678", "302", "2001", "15502", "아모스의 활", "무기", 5, "2024-01-10 10:00:00");

        assertThat(pool.match(Game.GENSHIN, early)).isEqualTo(StandardPool.Match.AMBIGUOUS);
        assertThat(pool.match(Game.GENSHIN, late)).isEqualTo(StandardPool.Match.STANDARD);
    }

    private static GachaRecord pulledAt(String time) {
        return new GachaRecord("1", "812345678", "301", "2001", "", "타이나리", "캐릭터", 5, time);
    }
}
