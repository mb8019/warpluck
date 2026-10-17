package io.github.mb8019.warpluck.warp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.mb8019.warpluck.config.UserFacingException;

class WarpUrlTest {

    private static final List<String> ALLOWED = List.of("hoyoverse.com", "mihoyo.com");
    private static final String VALID = "https://public-operation-hkrpg-sg.hoyoverse.com/common/gacha_record/api/getGachaLog"
            + "?authkey_ver=1&sign_type=2&authkey=abc%2Bdef%2F%3D&lang=ko-kr&game_biz=hkrpg_global"
            + "&gacha_type=1&page=1&size=5&end_id=0";

    @Test
    void replacesPagingParamsAndKeepsEncodedAuthkey() {
        String page = WarpUrl.parse(VALID, ALLOWED).page("11", 3, 20, "1700000000000000123").toString();

        assertThat(page).startsWith("https://public-operation-hkrpg-sg.hoyoverse.com/common/gacha_record/api/getGachaLog?");
        assertThat(page).contains("authkey=abc%2Bdef%2F%3D", "authkey_ver=1", "game_biz=hkrpg_global");
        assertThat(page).contains("gacha_type=11", "page=3", "size=20", "end_id=1700000000000000123");
        assertThat(page).doesNotContain("gacha_type=1&", "size=5", "end_id=0");
    }

    @Test
    void extractsUrlFromPastedScriptOutput() {
        String pasted = "워프 기록 URL을 클립보드에 복사했어요:\n" + VALID + "\n";

        assertThat(WarpUrl.parse(pasted, ALLOWED).page("1", 1, 20, "0").getHost())
                .isEqualTo("public-operation-hkrpg-sg.hoyoverse.com");
    }

    @Test
    void acceptsChinaServerHost() {
        String cn = "https://public-operation-hkrpg.mihoyo.com/common/gacha_record/api/getGachaLog?authkey=x";

        assertThat(WarpUrl.parse(cn, ALLOWED)).isNotNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "not a url",
            "http://public-operation-hkrpg-sg.hoyoverse.com/common/gacha_record/api/getGachaLog?authkey=x",
            "https://evil.example.com/common/gacha_record/api/getGachaLog?authkey=x",
            "https://hoyoverse.com.evil.example.com/getGachaLog?authkey=x",
            "https://evilhoyoverse.com/getGachaLog?authkey=x",
            "https://public-operation-hkrpg-sg.hoyoverse.com/common/gacha_record/api/getGachaLog?authkey_ver=1",
            "https://webstatic-sea.hoyoverse.com/hkrpg/event/index.html?authkey=x"
    })
    void rejectsUrlsWeShouldNotCall(String raw) {
        assertThatThrownBy(() -> WarpUrl.parse(raw, ALLOWED)).isInstanceOf(UserFacingException.class);
    }
}
