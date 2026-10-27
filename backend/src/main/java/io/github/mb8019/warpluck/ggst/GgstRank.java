package io.github.mb8019.warpluck.ggst;

import java.util.List;

/**
 * 길티기어 -Strive- 공식 랭크. 레이팅이 1,000만 이상이면 Vanquisher(뱅퀴셔)이고 그 위 값이 DR, 아니면 RP다.
 *
 * @param name   랭크 이름 (게임과 같은 영어 이름, 예: "Platinum 3", "Vanquisher II Virtus")
 * @param family 색을 고르는 묶음: unranked, iron, bronze, silver, gold, platinum, diamond, vanquisher
 * @param points RP 또는 DR 값
 * @param unit   "RP" 또는 "DR"
 */
public record GgstRank(String name, String family, long points, String unit) {

    /** 레이팅이 이 값 이상이면 뱅퀴셔 (puddle.farm이 DR에 이 값을 더해 둔다) */
    static final long VANQUISHER_BASE = 10_000_000L;

    private record Step(long from, String name, String family) {
    }

    /** RP 구간 (높은 순) */
    private static final List<Step> RP_STEPS = List.of(
            new Step(40_800, "Diamond 3", "diamond"),
            new Step(36_600, "Diamond 2", "diamond"),
            new Step(32_400, "Diamond 1", "diamond"),
            new Step(28_400, "Platinum 3", "platinum"),
            new Step(24_400, "Platinum 2", "platinum"),
            new Step(20_400, "Platinum 1", "platinum"),
            new Step(18_000, "Gold 3", "gold"),
            new Step(15_600, "Gold 2", "gold"),
            new Step(13_200, "Gold 1", "gold"),
            new Step(11_000, "Silver 3", "silver"),
            new Step(8_800, "Silver 2", "silver"),
            new Step(6_600, "Silver 1", "silver"),
            new Step(5_400, "Bronze 3", "bronze"),
            new Step(4_200, "Bronze 2", "bronze"),
            new Step(3_000, "Bronze 1", "bronze"),
            new Step(2_000, "Iron 3", "iron"),
            new Step(1_000, "Iron 2", "iron"),
            new Step(1, "Iron 1", "iron"));

    /** DR 구간 (높은 순) */
    private static final List<Step> DR_STEPS = List.of(
            new Step(1_800, "Vanquisher III Vindex", "vanquisher"),
            new Step(1_700, "Vanquisher II Virtus", "vanquisher"),
            new Step(1_600, "Vanquisher I Ignis", "vanquisher"),
            new Step(Long.MIN_VALUE, "Vanquisher", "vanquisher"));

    static GgstRank of(long rating) {
        if (rating >= VANQUISHER_BASE) {
            long dr = rating - VANQUISHER_BASE;
            Step step = DR_STEPS.stream().filter(candidate -> dr >= candidate.from()).findFirst().orElseThrow();
            return new GgstRank(step.name(), step.family(), dr, "DR");
        }
        for (Step step : RP_STEPS) {
            if (rating >= step.from()) {
                return new GgstRank(step.name(), step.family(), rating, "RP");
            }
        }
        return new GgstRank("Unranked", "unranked", Math.max(rating, 0), "RP");
    }
}
