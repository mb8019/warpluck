package io.github.mb8019.warpluck.gacha;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import io.github.mb8019.warpluck.config.UserFacingException;

class KuroLinkTest {

    static final String GLOBAL = "https://aki-gm-resources-oversea.aki-game.net/aki/gacha/index.html#/record"
            + "?svr_id=591d6af3a3090d8ea00d8f86cf6d7501&player_id=500123456&lang=ko&gacha_id=100001&gacha_type=6"
            + "&svr_area=global&record_id=6f1a2b3c4d5e6f708192a3b4c5d6e7f8&resources_id=917dfa695d6c6634ee4e972bb9168f6a";

    @Test
    void readsValuesFromTheFragment() {
        KuroLink link = KuroLink.parse(GLOBAL);

        assertThat(link.china()).isFalse();
        assertThat(link.playerId()).isEqualTo("500123456");
        assertThat(link.serverId()).isEqualTo("591d6af3a3090d8ea00d8f86cf6d7501");
        assertThat(link.recordId()).isEqualTo("6f1a2b3c4d5e6f708192a3b4c5d6e7f8");
        assertThat(link.cardPoolId()).isEqualTo("917dfa695d6c6634ee4e972bb9168f6a");
        assertThat(link.language()).isEqualTo("ko");
    }

    @Test
    void chinaLinksUseTheChinaServer() {
        String china = GLOBAL.replace("aki-gm-resources-oversea.aki-game.net", "aki-gm-resources.aki-game.com")
                .replace("svr_area=global", "svr_area=cn");

        assertThat(KuroLink.parse(china).china()).isTrue();
    }

    @Test
    void findsTheLinkInPastedScriptOutput() {
        String pasted = "명조 튜닝 기록 링크를 복사했어요:\n" + GLOBAL + ".\n이 링크는 몇 시간 동안만 쓸 수 있어요.";

        assertThat(KuroLink.parse(pasted).playerId()).isEqualTo("500123456");
        assertThat(KuroLink.present(pasted)).isTrue();
    }

    @Test
    void defaultsToKoreanWhenTheLinkHasNoLanguage() {
        assertThat(KuroLink.parse(GLOBAL.replace("&lang=ko", "")).language()).isEqualTo("ko");
    }

    @Test
    void rejectsOtherHosts() {
        String other = GLOBAL.replace("aki-gm-resources-oversea.aki-game.net", "aki-game.net.evil.example");

        assertThatThrownBy(() -> KuroLink.parse(other))
                .isInstanceOf(UserFacingException.class)
                .hasMessageContaining("명조 튜닝 기록 링크가 아니에요");
        assertThat(KuroLink.present(other)).isFalse();
    }

    @Test
    void rejectsCutLinks() {
        String cut = GLOBAL.substring(0, GLOBAL.indexOf("&record_id"));

        assertThatThrownBy(() -> KuroLink.parse(cut))
                .isInstanceOf(UserFacingException.class)
                .hasMessageContaining("빠져 있어요");
        assertThatThrownBy(() -> KuroLink.parse(GLOBAL.replace("player_id=500123456", "player_id=abc")))
                .hasMessageContaining("UID(player_id)");
        assertThatThrownBy(() -> KuroLink.parse(" ")).hasMessageContaining("붙여넣어 주세요");
    }

    @Test
    void rejectsValuesThatCouldBreakTheRequest() {
        // 요청 본문에만 쓰지만, 이상한 값은 미리 막는다
        assertThatThrownBy(() -> KuroLink.parse(GLOBAL.replace("record_id=6f1a", "record_id=%22%7D%2C%7B")))
                .isInstanceOf(UserFacingException.class);
    }

    @Test
    void doesNotPrintTheRecordId() {
        assertThat(KuroLink.parse(GLOBAL).toString()).doesNotContain("6f1a2b3c4d5e6f708192a3b4c5d6e7f8");
    }
}
