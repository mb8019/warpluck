package io.github.mb8019.warpluck.limbus;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

class LimbusRewardControllerTest {

    @Nested
    // 꺼 두면 바깥에 묻지 않고 "볼 수 없어요"로 답한다
    @SpringBootTest(properties = {"warpluck.ai.api-key=", "warpluck.limbus-rewards.enabled=false", "warpluck.limbus.enabled=false",
            "warpluck.enka.enabled=false", "warpluck.codes.enabled=false", "warpluck.bluearchive.enabled=false", "warpluck.ggst.enabled=false"})
    @AutoConfigureMockMvc
    class TurnedOff {

        @Autowired
        private MockMvc mockMvc;

        @Test
        void saysItIsUnavailable() throws Exception {
            mockMvc.perform(get("/api/limbus/rewards"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.detail").value("지금은 림버스 컴퍼니 우편 보상을 볼 수 없어요."));
        }
    }

    @Nested
    // 켜 두고 바깥 주소는 닿지 않는 곳으로: 아직 받은 것이 없을 때의 모양만 본다
    @SpringBootTest(properties = {"warpluck.ai.api-key=", "warpluck.limbus-rewards.steam-events-url=http://127.0.0.1:9/events",
            "warpluck.limbus.enabled=false", "warpluck.enka.enabled=false", "warpluck.codes.enabled=false",
            "warpluck.bluearchive.enabled=false", "warpluck.ggst.enabled=false"})
    @AutoConfigureMockMvc
    class TurnedOn {

        @Autowired
        private MockMvc mockMvc;

        @Test
        void answersWithWhatItHasEvenBeforeTheFirstCheck() throws Exception {
            mockMvc.perform(get("/api/limbus/rewards"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.rewards").isArray())
                    .andExpect(jsonPath("$.stale").isBoolean());
        }
    }
}
