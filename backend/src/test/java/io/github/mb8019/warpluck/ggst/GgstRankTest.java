package io.github.mb8019.warpluck.ggst;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class GgstRankTest {

    @Test
    void namesRpRanksByTheirLowerBound() {
        assertThat(GgstRank.of(1)).isEqualTo(new GgstRank("Iron 1", "iron", 1, "RP"));
        assertThat(GgstRank.of(999).name()).isEqualTo("Iron 1");
        assertThat(GgstRank.of(1_000).name()).isEqualTo("Iron 2");
        assertThat(GgstRank.of(2_999).name()).isEqualTo("Iron 3");
        assertThat(GgstRank.of(3_000)).isEqualTo(new GgstRank("Bronze 1", "bronze", 3_000, "RP"));
        assertThat(GgstRank.of(6_600).name()).isEqualTo("Silver 1");
        assertThat(GgstRank.of(13_200).name()).isEqualTo("Gold 1");
        assertThat(GgstRank.of(20_399).name()).isEqualTo("Gold 3");
        assertThat(GgstRank.of(20_400).name()).isEqualTo("Platinum 1");
        assertThat(GgstRank.of(28_400)).isEqualTo(new GgstRank("Platinum 3", "platinum", 28_400, "RP"));
        assertThat(GgstRank.of(32_400).name()).isEqualTo("Diamond 1");
        assertThat(GgstRank.of(40_800).name()).isEqualTo("Diamond 3");
        // 다이아 3 위로 RP가 더 쌓여도 뱅퀴셔 승급 전까지는 다이아 3
        assertThat(GgstRank.of(99_999).name()).isEqualTo("Diamond 3");
    }

    @Test
    void readsVanquisherDrAboveTenMillion() {
        assertThat(GgstRank.of(10_000_000)).isEqualTo(new GgstRank("Vanquisher", "vanquisher", 0, "DR"));
        assertThat(GgstRank.of(10_001_599)).isEqualTo(new GgstRank("Vanquisher", "vanquisher", 1_599, "DR"));
        assertThat(GgstRank.of(10_001_600).name()).isEqualTo("Vanquisher I Ignis");
        assertThat(GgstRank.of(10_001_700).name()).isEqualTo("Vanquisher II Virtus");
        assertThat(GgstRank.of(10_001_800).name()).isEqualTo("Vanquisher III Vindex");
        assertThat(GgstRank.of(10_002_205)).isEqualTo(new GgstRank("Vanquisher III Vindex", "vanquisher", 2_205, "DR"));
    }

    @Test
    void treatsZeroOrBrokenRatingAsUnranked() {
        assertThat(GgstRank.of(0)).isEqualTo(new GgstRank("Unranked", "unranked", 0, "RP"));
        assertThat(GgstRank.of(-5)).isEqualTo(new GgstRank("Unranked", "unranked", 0, "RP"));
    }
}
