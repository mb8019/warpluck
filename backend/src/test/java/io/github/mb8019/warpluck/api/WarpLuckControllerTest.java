package io.github.mb8019.warpluck.api;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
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

// API 키가 환경 변수에 있어도 테스트에서 실제 Claude를 부르지 않게 비운다
@SpringBootTest(properties = "warpluck.ai.api-key=")
@AutoConfigureMockMvc
class WarpLuckControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void demoReturnsDeterministicReport() throws Exception {
        mockMvc.perform(get("/api/demo").param("seed", "42"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pools", hasSize(4)))
                .andExpect(jsonPath("$.pools[0].pool").value("CHARACTER_EVENT"))
                .andExpect(jsonPath("$.overall.topPercent", notNullValue()))
                .andExpect(jsonPath("$.summary.pools", hasSize(3)));
    }

    @Test
    void rejectsNonHoyoverseUrlWithKoreanMessage() throws Exception {
        mockMvc.perform(post("/api/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"https://example.com/getGachaLog?authkey=x\",\"fullHistory\":false}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("호요버스 워프 기록 URL이 아니에요."));
    }

    @Test
    void fullHistoryIsOptional() throws Exception {
        mockMvc.perform(post("/api/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"https://example.com/getGachaLog?authkey=x\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("호요버스 워프 기록 URL이 아니에요."));
    }

    @Test
    void malformedBodyGetsKoreanMessage() throws Exception {
        mockMvc.perform(post("/api/analyze").contentType(MediaType.APPLICATION_JSON).content("not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("요청 값이 올바르지 않아요."));
    }

    @Test
    void commentFallsBackToTemplateWithoutApiKey() throws Exception {
        mockMvc.perform(post("/api/comment")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"overallTopPercent\":12.3,\"pools\":[]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("template"))
                .andExpect(jsonPath("$.text").value(org.hamcrest.Matchers.containsString("상위 12.3%")));
    }

    @Test
    void rejectsOutOfRangeSummary() throws Exception {
        mockMvc.perform(post("/api/comment")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"overallTopPercent\":250,\"pools\":[]}"))
                .andExpect(status().isBadRequest());
    }
}
