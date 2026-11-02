package io.github.mb8019.warpluck.broadcast;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class LinksTest {

    @Test
    void prefersTheStreamThenShortLinkThenChannelThenTwitch() {
        assertThat(Links.best("https://www.twitch.tv/honkaistarrail https://youtube.com/live/ODRQ2MXjKTY?feature=share"))
                .isEqualTo("https://www.youtube.com/live/ODRQ2MXjKTY");
        assertThat(Links.best("x https://www.youtube.com/@ZZZ_KO https://hoyo.link/ytTbjVVwf")).isEqualTo("https://hoyo.link/ytTbjVVwf");
        assertThat(Links.best("보러 가기 YouTube>> https://www.youtube.com/@ZZZ_KO")).isEqualTo("https://www.youtube.com/@ZZZ_KO");
        assertThat(Links.best("https://www.twitch.tv/honkaistarrail")).isEqualTo("https://www.twitch.tv/honkaistarrail");
        assertThat(Links.best("https://www.youtube.com/watch?feature=share&amp;v=LHjOwvjrrVE&t=10")).isEqualTo("https://www.youtube.com/watch?v=LHjOwvjrrVE");
        assertThat(Links.best("https://youtu.be/Xitk8QV_n_g?si=abc")).isEqualTo("https://youtu.be/Xitk8QV_n_g");
    }

    @Test
    void ignoresAnythingElse() {
        // 이미지, 다른 사이트, 비슷하게 생긴 주소는 고르지 않는다
        assertThat(Links.best("https://upload-os-bbs.hoyolab.com/upload/a.jpg https://evil.test/youtube.com/live/ODRQ2MXjKTY")).isNull();
        assertThat(Links.best("https://youtube.com.evil.test/live/ODRQ2MXjKTY")).isNull();
        assertThat(Links.best("https://www.youtube.com/live/short")).isNull();
        assertThat(Links.best("javascript:alert(1)")).isNull();
        assertThat(Links.best(null)).isNull();
    }

    @Test
    void listsStreamsInOrderWithoutRepeats() {
        String html = "<a href=\"https://www.youtube.com/@bluearchive_kr\">채널</a> <a href=\"https://youtube.com/live/LHjOwvjrrVE?feature=share\">토</a>"
                + " <a href=\"https://youtube.com/live/Xitk8QV_n_g?feature=share\">일</a> <a href=\"https://youtube.com/live/LHjOwvjrrVE\">토</a>";
        assertThat(Links.streams(html)).containsExactly("https://www.youtube.com/live/LHjOwvjrrVE", "https://www.youtube.com/live/Xitk8QV_n_g");
        assertThat(Links.channel(html)).isEqualTo("https://www.youtube.com/@bluearchive_kr");
    }
}
