package io.github.mb8019.warpluck.endgame;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

class EndgameControllerTest {

    @Nested
    // 꺼 두면 바깥에 묻지 않고 "볼 수 없어요"로 답한다 (일퀘 체크는 2주 기준일로 계산한다)
    @SpringBootTest(properties = {"warpluck.ai.api-key=", "warpluck.endgame.enabled=false", "warpluck.ggst-news.enabled=false",
            "warpluck.broadcasts.enabled=false", "warpluck.limbus.enabled=false", "warpluck.enka.enabled=false", "warpluck.codes.enabled=false",
            "warpluck.bluearchive.enabled=false", "warpluck.ggst.enabled=false"})
    @AutoConfigureMockMvc
    class TurnedOff {

        @Autowired
        private MockMvc mockMvc;

        @Test
        void saysItIsUnavailable() throws Exception {
            mockMvc.perform(get("/api/games/starrail/endgame"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.detail").value("지금은 고난이도 콘텐츠 일정을 볼 수 없어요."));
        }
    }

    @Nested
    // 켜 두고 바깥 주소는 닿지 않는 곳으로: 아직 받은 것이 없을 때의 모양만 본다
    @SpringBootTest(properties = {"warpluck.ai.api-key=", "warpluck.endgame.hoyolab-url=http://127.0.0.1:9", "warpluck.ggst-news.enabled=false",
            "warpluck.broadcasts.enabled=false", "warpluck.limbus.enabled=false", "warpluck.enka.enabled=false", "warpluck.codes.enabled=false",
            "warpluck.bluearchive.enabled=false", "warpluck.ggst.enabled=false"})
    @AutoConfigureMockMvc
    class TurnedOn {

        @Autowired
        private MockMvc mockMvc;

        @Test
        void answersWithWhatItHasEvenBeforeTheFirstCheck() throws Exception {
            mockMvc.perform(get("/api/games/starrail/endgame"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.game").value("starrail"))
                    .andExpect(jsonPath("$.seasons").isArray())
                    .andExpect(jsonPath("$.stale").isBoolean());
        }

        @Test
        void otherGamesAreNotSupportedYet() throws Exception {
            for (String game : new String[] {"genshin", "zzz", "wuwa", "bluearchive", "nope"}) {
                mockMvc.perform(get("/api/games/" + game + "/endgame"))
                        .andExpect(status().isNotFound())
                        .andExpect(jsonPath("$.detail").value("고난이도 콘텐츠 일정을 지원하지 않는 게임이에요."));
            }
        }
    }
}
