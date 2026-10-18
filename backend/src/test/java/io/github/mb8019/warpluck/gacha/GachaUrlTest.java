package io.github.mb8019.warpluck.gacha;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.mb8019.warpluck.config.UserFacingException;
import io.github.mb8019.warpluck.game.Game;

class GachaUrlTest {

    private static final List<String> ALLOWED = List.of("hoyoverse.com", "mihoyo.com");
    private static final String VALID = "https://public-operation-hkrpg-sg.hoyoverse.com/common/gacha_record/api/getGachaLog"
            + "?authkey_ver=1&sign_type=2&authkey=abc%2Bdef%2F%3D&lang=ko-kr&game_biz=hkrpg_global"
            + "&gacha_type=1&page=1&size=5&end_id=0";

    @Test
    void replacesPagingParamsAndKeepsEncodedAuthkey() {
        String page = GachaUrl.parse(VALID, Game.STAR_RAIL, ALLOWED).page("gacha_type", "11", 3, 20, "1700000000000000123").toString();

        assertThat(page).startsWith("https://public-operation-hkrpg-sg.hoyoverse.com/common/gacha_record/api/getGachaLog?");
        assertThat(page).contains("authkey=abc%2Bdef%2F%3D", "authkey_ver=1", "game_biz=hkrpg_global", "lang=ko-kr");
        assertThat(page).contains("gacha_type=11", "page=3", "size=20", "end_id=1700000000000000123");
        assertThat(page).doesNotContain("gacha_type=1&", "size=5", "end_id=0", "lang=ko-kr&lang");
    }

    @Test
    void extractsUrlFromPastedScriptOutput() {
        String pasted = "워프 기록 URL을 클립보드에 복사했어요:\n" + VALID + "\n";

        assertThat(GachaUrl.parse(pasted, Game.STAR_RAIL, ALLOWED).page("gacha_type", "1", 1, 20, "0").getHost())
                .isEqualTo("public-operation-hkrpg-sg.hoyoverse.com");
    }

    @Test
    void acceptsChinaServerHost() {
        String cn = "https://public-operation-hkrpg.mihoyo.com/common/gacha_record/api/getGachaLog?authkey=x";

        assertThat(GachaUrl.parse(cn, Game.STAR_RAIL, ALLOWED)).isNotNull();
    }

    @Test
    void usesEachGamesPoolParameter() {
        String zzz = "https://public-operation-nap-sg.hoyoverse.com/common/gacha_record/api/getGachaLog"
                + "?authkey=k&game_biz=nap_global&real_gacha_type=2&gacha_type=2001&lang=en&size=5";

        String page = GachaUrl.parse(zzz, Game.ZZZ, ALLOWED).page(Game.ZZZ.poolParam(), "3", 1, 20, "0").toString();

        assertThat(page).contains(Game.ZZZ.poolParam() + "=3", "lang=ko-kr", "authkey=k");
        assertThat(page).doesNotContain("real_gacha_type=2", "gacha_type=2001", "lang=en");
    }

    @Test
    void rebuildsApiUrlFromInGameWebPageUrl() {
        String webview = "https://gs.hoyoverse.com/nap/event/e20230424gacha/index.html?authkey_ver=1&authkey=k%2B1&game_biz=nap_global";
        String china = "https://webstatic.mihoyo.com/hk4e/event/e20190909gacha-v3/index.html?authkey=k&game_biz=hk4e_cn";

        assertThat(GachaUrl.parse(webview, Game.ZZZ, ALLOWED).page("real_gacha_type", "2", 1, 20, "0").toString())
                .startsWith("https://public-operation-nap-sg.hoyoverse.com/common/gacha_record/api/getGachaLog?")
                .contains("authkey=k%2B1", "game_biz=nap_global");
        assertThat(GachaUrl.parse(china, Game.GENSHIN, ALLOWED).page("gacha_type", "301", 1, 20, "0").getHost())
                .isEqualTo("public-operation-hk4e.mihoyo.com");
        // 웹페이지 주소의 game_biz로 다른 게임인 걸 알아챈다
        assertThatThrownBy(() -> GachaUrl.parse(webview, Game.STAR_RAIL, ALLOWED)).isInstanceOf(UserFacingException.class);
    }

    @Test
    void rejectsUrlOfAnotherGame() {
        String genshin = "https://public-operation-hk4e-sg.hoyoverse.com/gacha_info/api/getGachaLog?authkey=k&gacha_type=301";

        assertThatThrownBy(() -> GachaUrl.parse(genshin, Game.STAR_RAIL, ALLOWED))
                .isInstanceOf(UserFacingException.class)
                .hasMessage("원신 기록 URL이에요. 위에서 원신을 고른 뒤 다시 불러와 주세요.");
        assertThat(GachaUrl.parse(genshin, Game.GENSHIN, ALLOWED)).isNotNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "not a url",
            "http://public-operation-hkrpg-sg.hoyoverse.com/common/gacha_record/api/getGachaLog?authkey=x",
            "https://evil.example.com/common/gacha_record/api/getGachaLog?authkey=x",
            "https://hoyoverse.com.evil.example.com/getGachaLog?authkey=x",
            "https://evilhoyoverse.com/getGachaLog?authkey=x",
            "https://public-operation-hkrpg-sg.hoyoverse.com/common/gacha_record/api/getGachaLog?authkey_ver=1"
    })
    void rejectsUrlsWeShouldNotCall(String raw) {
        assertThatThrownBy(() -> GachaUrl.parse(raw, Game.STAR_RAIL, ALLOWED)).isInstanceOf(UserFacingException.class);
    }
}
