package io.github.mb8019.warpluck.gacha;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import io.github.mb8019.warpluck.TestFixtures;
import io.github.mb8019.warpluck.config.UserFacingException;
import io.github.mb8019.warpluck.game.Game;

class GachaClientsTest {

    private static final String STAR_RAIL = "https://public-operation-hkrpg-sg.hoyoverse.com/common/gacha_record/api/getGachaLog"
            + "?authkey_ver=1&authkey=abc&game_biz=hkrpg_global&lang=ko-kr";

    private final GachaClients clients = new GachaClients(
            new HoyoGachaClient(RestClient.create(), TestFixtures.properties()),
            new KuroGachaClient(RestClient.create(), TestFixtures.properties()));

    @Test
    void picksTheParserByGame() {
        assertThat(clients.parseUrl(Game.WUTHERING_WAVES, KuroLinkTest.GLOBAL)).isInstanceOf(KuroLink.class);
        assertThat(clients.parseUrl(Game.STAR_RAIL, STAR_RAIL)).isInstanceOf(GachaUrl.class);
    }

    @Test
    void wuwaLinkWithAnotherGameSelected() {
        assertThatThrownBy(() -> clients.parseUrl(Game.STAR_RAIL, KuroLinkTest.GLOBAL))
                .isInstanceOf(UserFacingException.class)
                .hasMessage("명조 기록 URL이에요. 위에서 명조를 고른 뒤 다시 불러와 주세요.");
    }

    @Test
    void hoyoverseUrlWithWuwaSelected() {
        assertThatThrownBy(() -> clients.parseUrl(Game.WUTHERING_WAVES, STAR_RAIL))
                .isInstanceOf(UserFacingException.class)
                .hasMessage("붕괴: 스타레일 기록 URL이에요. 위에서 붕괴: 스타레일을 고른 뒤 다시 불러와 주세요.");
    }

    @Test
    void otherTextKeepsTheWuwaMessage() {
        assertThatThrownBy(() -> clients.parseUrl(Game.WUTHERING_WAVES, "https://example.com/?a=1"))
                .isInstanceOf(UserFacingException.class)
                .hasMessageContaining("명조 튜닝 기록 링크가 아니에요");
    }
}
