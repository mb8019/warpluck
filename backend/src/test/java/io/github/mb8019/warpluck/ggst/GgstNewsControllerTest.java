package io.github.mb8019.warpluck.ggst;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

class GgstNewsControllerTest {

    @Nested
    // 꺼 두면 바깥에 묻지 않고 "볼 수 없어요"로 답한다
    @SpringBootTest(properties = {"warpluck.ai.api-key=", "warpluck.ggst-news.enabled=false", "warpluck.broadcasts.enabled=false",
            "warpluck.limbus.enabled=false", "warpluck.enka.enabled=false", "warpluck.codes.enabled=false", "warpluck.bluearchive.enabled=false",
            "warpluck.ggst.enabled=false"})
    @AutoConfigureMockMvc
    class TurnedOff {

        @Autowired
        private MockMvc mockMvc;

        @Test
        void saysItIsUnavailable() throws Exception {
            mockMvc.perform(get("/api/ggst/news"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.detail").value("지금은 길티기어 새소식을 볼 수 없어요."));
        }
    }

    @Nested
    // 켜 두고 바깥 주소는 닿지 않는 곳으로: 아직 받은 것이 없을 때의 모양만 본다
    @SpringBootTest(properties = {"warpluck.ai.api-key=", "warpluck.ggst-news.steam-news-url=http://127.0.0.1:9/news",
            "warpluck.broadcasts.enabled=false", "warpluck.limbus.enabled=false", "warpluck.enka.enabled=false", "warpluck.codes.enabled=false",
            "warpluck.bluearchive.enabled=false", "warpluck.ggst.enabled=false"})
    @AutoConfigureMockMvc
    class TurnedOn {

        @Autowired
        private MockMvc mockMvc;

        @Test
        void answersWithWhatItHasEvenBeforeTheFirstCheck() throws Exception {
            mockMvc.perform(get("/api/ggst/news"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.announcements").isArray())
                    .andExpect(jsonPath("$.stale").isBoolean());
        }
    }
}
