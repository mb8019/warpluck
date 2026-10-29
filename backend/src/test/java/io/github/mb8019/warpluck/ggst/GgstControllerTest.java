package io.github.mb8019.warpluck.ggst;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

// 전적 받기를 끄고(바깥 서버에 묻지 않는다) 입력 확인과 오류 문장만 본다
@SpringBootTest(properties = {"warpluck.ai.api-key=", "warpluck.limbus.enabled=false", "warpluck.enka.enabled=false", "warpluck.codes.enabled=false",
        "warpluck.bluearchive.enabled=false", "warpluck.ggst.enabled=false"})
@AutoConfigureMockMvc
class GgstControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void checksTheNicknameAndPlayerNumber() throws Exception {
        mockMvc.perform(get("/api/ggst/search").param("name", "   "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("닉네임을 1~40자로 입력해 주세요."));
        mockMvc.perform(get("/api/ggst/search").param("name", "x".repeat(41)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/ggst/search").param("name", "a\u0000b"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/ggst/search"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("요청 값이 올바르지 않아요."));
        // 64비트 정수보다 큰 번호도 잘못된 번호 (puddle.farm이 거절해서 "받지 못했어요"로 보이지 않게)
        for (String bad : new String[] {"abc", "12345678901234567890", "9223372036854775808", "-1", "1e5"}) {
            mockMvc.perform(get("/api/ggst/players/" + bad))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail").value("플레이어 번호가 올바르지 않아요."));
        }
    }

    @Test
    void saysWhenStatsAreTurnedOff() throws Exception {
        mockMvc.perform(get("/api/ggst/search").param("name", "daru"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail").value("지금은 길티기어 전적을 볼 수 없어요."));
        mockMvc.perform(get("/api/ggst/players/210806220014717141"))
                .andExpect(status().isServiceUnavailable());
        mockMvc.perform(get("/api/ggst/players/9223372036854775807"))
                .andExpect(status().isServiceUnavailable());
    }
}
