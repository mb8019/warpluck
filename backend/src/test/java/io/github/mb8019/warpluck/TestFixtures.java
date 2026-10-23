package io.github.mb8019.warpluck;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import io.github.mb8019.warpluck.config.WarpLuckProperties;
import io.github.mb8019.warpluck.config.WarpLuckProperties.StandardItem;
import io.github.mb8019.warpluck.gacha.GachaRecord;
import io.github.mb8019.warpluck.game.BannerType;
import io.github.mb8019.warpluck.game.Game;
import io.github.mb8019.warpluck.game.ItemKind;
import io.github.mb8019.warpluck.game.StandardPool;

public final class TestFixtures {

    public static final String STANDARD_CHARACTER = "1003";
    public static final String FEATURED_CHARACTER = "1302";

    private TestFixtures() {
    }

    public static WarpLuckProperties properties() {
        return new WarpLuckProperties(
                Map.of(
                        "starrail", List.of(
                                new StandardItem(STANDARD_CHARACTER, ItemKind.CHARACTER, List.of("히메코", "Himeko"), null, false, null),
                                new StandardItem("1004", ItemKind.CHARACTER, List.of("웰트", "Welt"), null, false, null),
                                new StandardItem("23000", ItemKind.EQUIPMENT, List.of("은하수를 가르는 밤", "Night on the Milky Way"), null, false, null),
                                new StandardItem("23002", ItemKind.EQUIPMENT, List.of("대체 불가한 것", "Something Irreplaceable"), null, false, null)),
                        "genshin", List.of(
                                new StandardItem("10000016", ItemKind.CHARACTER, List.of("다이루크", "Diluc"), null, false, null),
                                new StandardItem("15502", ItemKind.EQUIPMENT, List.of("아모스의 활", "Amos' Bow"), null, false, null)),
                        "zzz", List.of(
                                new StandardItem("1181", ItemKind.CHARACTER, List.of("그레이스", "Grace"), null, false, null)),
                        "wuwa", List.of(
                                new StandardItem("1503", ItemKind.CHARACTER, List.of("벨리나", "Verina"), null, false, null),
                                new StandardItem("21020015", ItemKind.EQUIPMENT, List.of("천년의 회류", "Emerald of Genesis"), null, false, null))),
                new WarpLuckProperties.Hoyo(List.of("hoyoverse.com", "mihoyo.com"), Duration.ZERO, Duration.ofSeconds(5), 50, 5),
                new WarpLuckProperties.Kuro("https://kuro.test/gacha/record/query", "https://kuro-cn.test/gacha/record/query"),
                new WarpLuckProperties.Ai("", "claude-opus-5-5", 4000, true, 2),
                new WarpLuckProperties.Enka(false, "http://localhost", Duration.ofSeconds(1)));
    }

    public static StandardPool standardPool() {
        return new StandardPool(properties());
    }

    public static BannerType banner(Game game, String key) {
        return game.banners().stream().filter(banner -> banner.key().equals(key)).findFirst().orElseThrow();
    }

    /** n번째(1부터) 뽑기 기록 */
    public static GachaRecord pull(long n, String gachaType, String itemId, int rank) {
        return new GachaRecord(Long.toString(1_700_000_000_000_000_000L + n), "812345678", gachaType, "2001",
                itemId, "아이템 " + itemId, "캐릭터", rank, "2026-05-01 12:00:00");
    }
}
