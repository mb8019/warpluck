package io.github.mb8019.warpluck.bluearchive;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

// 쿠폰·미래시는 끄고(바깥 서버에 묻지 않는다) 응답 모양만 본다
@SpringBootTest(properties = {"warpluck.ai.api-key=", "warpluck.limbus.enabled=false", "warpluck.enka.enabled=false", "warpluck.codes.enabled=false",
        "warpluck.bluearchive.enabled=false"})
@AutoConfigureMockMvc
class BlueArchiveControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void calculatesLuckFromStackNumbers() throws Exception {
        mockMvc.perform(post("/api/bluearchive/luck").contentType(MediaType.APPLICATION_JSON).content("""
                        {"stacks":[{"kind":"NORMAL","pickups":[41,100,200],"current":57},{"kind":"SPECIAL","pickups":[],"current":0}]}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pickupRate").value(0.007))
                .andExpect(jsonPath("$.stacks[0].label").value("일반 모집 스택"))
                .andExpect(jsonPath("$.stacks[1].label").value("한정 픽업"))
                .andExpect(jsonPath("$.stacks[0].luck.fiveStarCount").value(3))
                .andExpect(jsonPath("$.stacks[0].luck.pulls").value(398))
                .andExpect(jsonPath("$.stacks[0].halfPity.played").value(2))
                .andExpect(jsonPath("$.stacks[0].halfPity.won").value(1))
                .andExpect(jsonPath("$.stacks[1].luck").doesNotExist())
                .andExpect(jsonPath("$.overall.topPercent").isNumber())
                // 종합에 쓰는 내부 점수는 응답에 넣지 않는다
                .andExpect(jsonPath("$.overall.score").doesNotExist());
    }

    @Test
    void explainsBadInputInKorean() throws Exception {
        mockMvc.perform(post("/api/bluearchive/luck").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"stacks\":[{\"kind\":\"NORMAL\",\"pickups\":[250],\"current\":0}]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("픽업이 나온 스택은 1~200 사이로 넣어 주세요."));
        mockMvc.perform(post("/api/bluearchive/luck").contentType(MediaType.APPLICATION_JSON).content("{\"stacks\":"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("요청 값이 올바르지 않아요."));
        mockMvc.perform(post("/api/bluearchive/luck").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"stacks\":[{\"kind\":\"NORMAL\",\"pickups\":[\"many\"],\"current\":0}]}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void reportsEmptyListsWhenFetchingIsTurnedOff() throws Exception {
        mockMvc.perform(get("/api/bluearchive/codes"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.game").value("bluearchive"))
                .andExpect(jsonPath("$.codes").isEmpty())
                .andExpect(jsonPath("$.checkedAt").doesNotExist());
        mockMvc.perform(get("/api/bluearchive/futures"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contents").isEmpty())
                .andExpect(jsonPath("$.checkedAt").doesNotExist());
    }
}
