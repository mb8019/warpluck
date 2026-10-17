package io.github.mb8019.warpluck;

import java.time.Duration;
import java.util.List;
import java.util.Set;

import io.github.mb8019.warpluck.config.WarpLuckProperties;
import io.github.mb8019.warpluck.warp.WarpRecord;

public final class TestFixtures {

    public static final String STANDARD_CHARACTER = "1003";
    public static final String FEATURED_CHARACTER = "1302";

    private TestFixtures() {
    }

    public static WarpLuckProperties properties() {
        return new WarpLuckProperties(
                Set.of(STANDARD_CHARACTER, "1004", "23000", "23002"),
                new WarpLuckProperties.Hoyo(List.of("hoyoverse.com", "mihoyo.com"), Duration.ZERO, Duration.ofSeconds(5), 50, 5),
                new WarpLuckProperties.Ai("", "claude-opus-5-5", 4000, true, 2));
    }

    /** n번째(1부터) 뽑기 기록 */
    public static WarpRecord pull(long n, String gachaType, String itemId, int rank) {
        return new WarpRecord(Long.toString(1_700_000_000_000_000_000L + n), "812345678", gachaType, "2001",
                itemId, "아이템 " + itemId, "캐릭터", rank, "2026-05-01 12:00:00");
    }
}
