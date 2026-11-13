package io.github.mb8019.warpluck.broadcast;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

class BroadcastControllerTest {

    @Nested
    // 꺼 두면 바깥에 묻지 않고 "볼 수 없어요"로 답한다
    @SpringBootTest(properties = {"warpluck.ai.api-key=", "warpluck.broadcasts.enabled=false", "warpluck.limbus.enabled=false",
            "warpluck.enka.enabled=false", "warpluck.codes.enabled=false", "warpluck.bluearchive.enabled=false", "warpluck.ggst.enabled=false"})
    @AutoConfigureMockMvc
    class TurnedOff {

        @Autowired
        private MockMvc mockMvc;

        @Test
        void saysItIsUnavailable() throws Exception {
            mockMvc.perform(get("/api/broadcasts/genshin"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.detail").value("지금은 특별방송 일정을 볼 수 없어요."));
        }
    }

    @Nested
    // 켜 두고 바깥 주소는 닿지 않는 곳으로: 아직 받은 것이 없을 때의 모양만 본다
    @SpringBootTest(properties = {"warpluck.ai.api-key=", "warpluck.broadcasts.hoyolab-url=http://127.0.0.1:9",
            "warpluck.broadcasts.forum-url=http://127.0.0.1:9", "warpluck.broadcasts.yostar-url=http://127.0.0.1:9",
            "warpluck.broadcasts.youtube-url=http://127.0.0.1:9", "warpluck.notify.youtube.feed-url=http://127.0.0.1:9/feeds/videos.xml", "warpluck.limbus.enabled=false", "warpluck.enka.enabled=false",
            "warpluck.codes.enabled=false", "warpluck.bluearchive.enabled=false", "warpluck.ggst.enabled=false"})
    @AutoConfigureMockMvc
    class TurnedOn {

        @Autowired
        private MockMvc mockMvc;

        @Autowired
        private BroadcastProperties properties;

        @Test
        void readsTheEndedEventsBoardToo() {
            // 끝난 방송 공지는 종료 이벤트(1053)로 옮겨진다
            assertThat(properties.forumBoards()).containsExactly("1039", "1018", "1053");
        }

        @Test
        void answersForEachGameWithABroadcastPage() throws Exception {
            for (String game : new String[] {"genshin", "starrail", "zzz", "wuwa", "bluearchive"}) {
                mockMvc.perform(get("/api/broadcasts/" + game))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.game").value(game))
                        .andExpect(jsonPath("$.broadcasts").isArray())
                        .andExpect(jsonPath("$.stale").isBoolean());
            }
        }

        @Test
        void refusesOtherGames() throws Exception {
            for (String game : new String[] {"ggst", "limbus", "GENSHIN", "nope"}) {
                mockMvc.perform(get("/api/broadcasts/" + game))
                        .andExpect(status().isNotFound())
                        .andExpect(jsonPath("$.detail").value("특별방송 일정이 없는 게임이에요."));
            }
        }
    }
}
