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

        @Test
        void doesNotFetchStarforceHistory() throws Exception {
            mockMvc.perform(post("/api/maplestory/starforce/history").contentType("application/json")
                            .content("{\"key\":\"test_0123456789abcdef\",\"from\":\"2026-11-01\",\"to\":\"2026-11-02\"}"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.detail").value("지금은 스타포스 기록을 받을 수 없어요."));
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

        private void refused(String body, String message) throws Exception {
            mockMvc.perform(post("/api/maplestory/starforce/history").contentType("application/json").content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString(message)))
                    // 받은 키를 되돌려 주지 않는다
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                            .string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("SECRETKEY"))));
        }

        private static String body(String key, String from, String to) {
            return "{\"key\":" + key + ",\"from\":" + from + ",\"to\":" + to + "}";
        }

        // 아래는 모두 넥슨에 묻기 전에 거절한다
        @Test
        void refusesStarforceRequestsWithAnOddKey() throws Exception {
            String day = "\"" + java.time.LocalDate.now(java.time.ZoneId.of("Asia/Seoul")).minusDays(1) + "\"";
            refused(body("\"\"", day, day), "키의 모양");
            refused(body("null", day, day), "키의 모양");
            refused(body("\"short\"", day, day), "키의 모양");
            refused(body("\"test_SECRETKEY 0123456789\"", day, day), "키의 모양");
            refused(body("\"test_SECRETKEY\\r\\nX-Evil: 1\"", day, day), "키의 모양");
            refused(body("\"test_SECRETKEY\\u0000abcdef\"", day, day), "키의 모양");
            refused(body("\"" + "a".repeat(301) + "\"", day, day), "키의 모양");
            refused(body("{\"a\":1}", day, day), "요청 값");
            refused(body("[\"test_SECRETKEY0123\"]", day, day), "요청 값");
        }

        @Test
        void refusesStarforceRequestsWithOddDates() throws Exception {
            String key = "\"test_SECRETKEY0123456789\"";
            java.time.LocalDate today = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Seoul"));
            String yesterday = "\"" + today.minusDays(1) + "\"";
            refused(body(key, "null", yesterday), "기간");
            refused(body(key, "\"어제\"", yesterday), "기간");
            refused(body(key, "\"2026-02-30\"", yesterday), "기간");
            refused(body(key, "\"2026-11-1\"", yesterday), "기간");
            refused(body(key, yesterday, "\"" + today.minusDays(2) + "\""), "기간");
            refused(body(key, yesterday, "\"" + today.plusDays(2) + "\""), "기간");
            refused(body(key, "\"2025-03-20\"", "\"2025-03-21\""), "기간");
            refused(body(key, "\"" + today.minusDays(16) + "\"", "\"" + today + "\""), "16일까지");
            refused("{}", "키의 모양");
            refused("[]", "요청 값");
            refused("", "요청 값");
            refused("{\"key\":", "요청 값");
        }

        @Test
        void answersWithNothingForTomorrowWithoutAskingNexon() throws Exception {
            // 방문자의 시계가 조금 빨라 내일을 묻는 경우: 넥슨에 묻지 않고 빈 기록, 저장하지 않게
            String tomorrow = "\"" + java.time.LocalDate.now(java.time.ZoneId.of("Asia/Seoul")).plusDays(1) + "\"";
            mockMvc.perform(post("/api/maplestory/starforce/history").contentType("application/json").content(body("\"test_SECRETKEY0123456789\"", tomorrow, tomorrow)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.attempts").isEmpty())
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("Cache-Control", "no-store"));
        }

        @Test
        void starforceHistoryIsPostOnly() throws Exception {
            mockMvc.perform(get("/api/maplestory/starforce/history")).andExpect(status().isMethodNotAllowed());
            mockMvc.perform(post("/api/maplestory/starforce/history").contentType("text/plain").content("x")).andExpect(status().isUnsupportedMediaType());
        }
    }
}
