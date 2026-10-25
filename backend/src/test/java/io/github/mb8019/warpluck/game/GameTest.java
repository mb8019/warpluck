package io.github.mb8019.warpluck.game;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import io.github.mb8019.warpluck.config.Josa;

class GameTest {

    @Test
    void groupsDetailedBannerNumbersByTheirChannel() {
        assertThat(Game.ZZZ.normalizeGachaType("2001")).isEqualTo("2");
        assertThat(Game.ZZZ.normalizeGachaType("3")).isEqualTo("3");
        assertThat(Game.GENSHIN.normalizeGachaType("400")).isEqualTo("400");
        assertThat(Game.GENSHIN.bannerOf("400")).map(BannerType::key).contains("CHARACTER_EVENT");
        assertThat(Game.STAR_RAIL.normalizeGachaType("21")).isEqualTo("21");
        // 원신 Lightrace 기원(op_gacha_type 5001)은 묶음 기원과 천장을 같이 쓴다
        assertThat(Game.GENSHIN.normalizeGachaType("5001")).isEqualTo("5001");
        assertThat(Game.GENSHIN.bannerOf("5001")).map(BannerType::key).contains("CHRONICLED");
    }

    @Test
    void zenlessTopRankIsFour() {
        assertThat(Game.ZZZ.isTop(4)).isTrue();
        assertThat(Game.ZZZ.isSecond(3)).isTrue();
        assertThat(Game.GENSHIN.isTop(5)).isTrue();
    }

    @Test
    void recognizesGameFromUrlParts() {
        assertThat(Game.fromHost("public-operation-hk4e-sg.hoyoverse.com")).contains(Game.GENSHIN);
        assertThat(Game.fromHost("public-operation-nap.mihoyo.com")).contains(Game.ZZZ);
        assertThat(Game.fromGameBiz("hkrpg_global")).contains(Game.STAR_RAIL);
        assertThat(Game.fromGameBiz("bh3_global")).isEmpty();
    }

    @Test
    void particlesFollowFinalConsonant() {
        assertThat(Josa.topic("기원")).isEqualTo("기원은");
        assertThat(Josa.topic("워프")).isEqualTo("워프는");
        assertThat(Josa.subject("S급")).isEqualTo("S급이");
        assertThat(Josa.object("젠레스 존 제로")).isEqualTo("젠레스 존 제로를");
        assertThat(Josa.object("붕괴: 스타레일")).isEqualTo("붕괴: 스타레일을");
    }
}
