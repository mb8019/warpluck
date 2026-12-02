package io.github.mb8019.warpluck.maplestory;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

class MapleControllerTest {

    @Nested
    // 꺼 두면 바깥에 묻지 않고 "볼 수 없어요"로 답한다
    @SpringBootTest(properties = {"warpluck.ai.api-key=", "warpluck.maplestory.enabled=false", "warpluck.limbus.enabled=false",
            "warpluck.enka.enabled=false", "warpluck.codes.enabled=false", "warpluck.bluearchive.enabled=false", "warpluck.ggst.enabled=false"})
    @AutoConfigureMockMvc
    class TurnedOff {

        @Autowired
        private MockMvc mockMvc;

        @Test
        void saysItIsUnavailable() throws Exception {
            mockMvc.perform(get("/api/maplestory/news"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.detail").value("지금은 메이플스토리 소식을 볼 수 없어요."));
        }
    }

    @Nested
    // 키가 없으면(기본값) 받으러 가지 않고 "준비 중"의 모양으로 답한다
    @SpringBootTest(properties = {"warpluck.ai.api-key=", "warpluck.maplestory.api-key=", "warpluck.limbus.enabled=false",
            "warpluck.enka.enabled=false", "warpluck.codes.enabled=false", "warpluck.bluearchive.enabled=false", "warpluck.ggst.enabled=false"})
    @AutoConfigureMockMvc
    class WithoutAKey {

        @Autowired
        private MockMvc mockMvc;

        @Test
        void answersThatItIsNotReady() throws Exception {
            mockMvc.perform(get("/api/maplestory/news"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.available").value(false))
                    .andExpect(jsonPath("$.events").isEmpty())
                    .andExpect(jsonPath("$.maintenance").isEmpty())
                    .andExpect(jsonPath("$.updates").isEmpty())
                    .andExpect(jsonPath("$.sunday").doesNotExist());
        }

        @Test
        void refusesOtherMethods() throws Exception {
            mockMvc.perform(post("/api/maplestory/news")).andExpect(status().isMethodNotAllowed());
        }
    }
}
