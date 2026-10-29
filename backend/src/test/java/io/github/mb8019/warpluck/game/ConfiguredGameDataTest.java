package io.github.mb8019.warpluck.game;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import io.github.mb8019.warpluck.gacha.GachaRecord;
import io.github.mb8019.warpluck.game.StandardPool.Match;

/** application.yml의 상시 목록이 날짜·판정 불가 표시까지 제대로 읽히는지 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {"warpluck.ai.api-key=", "warpluck.limbus.enabled=false",
        "warpluck.enka.enabled=false"})
class ConfiguredGameDataTest {

    @Autowired
    private StandardPool pool;

    private static GachaRecord record(String itemId, String name, String time) {
        return new GachaRecord("1", "800000001", "301", "0", itemId, name, "캐릭터", 5, time);
    }

    @Test
    void genshinMatchesByNameBecauseApiLeavesItemIdEmpty() {
        assertThat(pool.match(Game.GENSHIN, record("", "다이루크", "2026-05-01 12:00:00"))).isEqualTo(Match.STANDARD);
        assertThat(pool.match(Game.GENSHIN, record("", "Diluc", "2026-05-01 12:00:00"))).isEqualTo(Match.STANDARD);
        assertThat(pool.match(Game.GENSHIN, record("", "라이덴 쇼군", "2026-05-01 12:00:00"))).isEqualTo(Match.NONE);
        assertThat(pool.match(Game.GENSHIN, record("13505", "화박연", "2026-05-01 12:00:00"))).isEqualTo(Match.STANDARD);
    }

    @Test
    void itemsJoinTheStandardPoolOnTheirDate() {
        // 타이나리는 2022-09-28부터 상시: 그 전에 나왔다면 자기 픽업 배너였다
        assertThat(pool.match(Game.GENSHIN, record("", "타이나리", "2022-09-01 12:00:00"))).isEqualTo(Match.NONE);
        assertThat(pool.match(Game.GENSHIN, record("", "타이나리", "2026-01-01 12:00:00"))).isEqualTo(Match.STANDARD);
    }

    @Test
    void celestialInvitationCandidatesAreAmbiguous() {
        assertThat(pool.match(Game.STAR_RAIL, record("1003", "히메코", "2026-05-01 12:00:00"))).isEqualTo(Match.STANDARD);
        assertThat(pool.match(Game.STAR_RAIL, record("1205", "블레이드", "2026-05-01 12:00:00"))).isEqualTo(Match.AMBIGUOUS);
        assertThat(pool.match(Game.STAR_RAIL, record("1205", "블레이드", "2024-01-01 12:00:00"))).isEqualTo(Match.NONE);
        assertThat(pool.match(Game.ZZZ, record("1181", "그레이스", "2026-05-01 12:00:00"))).isEqualTo(Match.STANDARD);
        assertThat(pool.match(Game.ZZZ, record("1221", "야나기", "2026-08-01 12:00:00"))).isEqualTo(Match.AMBIGUOUS);
    }

    @ParameterizedTest
    @EnumSource(Game.class)
    void everyEventBannerHasStandardItemsToLoseTo(Game game) {
        for (BannerType banner : game.banners()) {
            if (banner.hasFeatured()) {
                assertThat(pool.items(game, banner.itemKind())).as(banner.key()).isNotEmpty();
            }
        }
    }
}
