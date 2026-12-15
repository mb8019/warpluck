package io.github.mb8019.warpluck.income;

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

class IncomeControllerTest {

    @Nested
    // 고난이도 일정을 꺼 두면 버전 기간도 읽지 않으니 "계산할 수 없어요"로 답한다
    @SpringBootTest(properties = {"warpluck.ai.api-key=", "warpluck.endgame.enabled=false", "warpluck.wuwa-income.enabled=false", "warpluck.hoyo-income.genshin-enabled=false", "warpluck.hoyo-income.zzz-enabled=false", "warpluck.ggst-news.enabled=false",
            "warpluck.broadcasts.enabled=false", "warpluck.limbus.enabled=false", "warpluck.enka.enabled=false", "warpluck.codes.enabled=false",
            "warpluck.bluearchive.enabled=false", "warpluck.ggst.enabled=false"})
    @AutoConfigureMockMvc
    class TurnedOff {

        @Autowired
        private MockMvc mockMvc;

        @Test
        void saysItIsUnavailable() throws Exception {
            mockMvc.perform(get("/api/games/starrail/income"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.detail").value("지금은 버전 재화를 계산할 수 없어요."));
        }

        @Test
        void saysTheSameForGenshin() throws Exception {
            mockMvc.perform(get("/api/games/genshin/income"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.detail").value("지금은 버전 재화를 계산할 수 없어요."));
        }

        @Test
        void saysTheSameForZenless() throws Exception {
            mockMvc.perform(get("/api/games/zzz/income"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.detail").value("지금은 버전 재화를 계산할 수 없어요."));
        }

        @Test
        void saysTheSameForWutheringWaves() throws Exception {
            mockMvc.perform(get("/api/games/wuwa/income"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.detail").value("지금은 버전 재화를 계산할 수 없어요."));
        }
    }

    @Nested
    // 켜 두고 바깥 주소는 닿지 않는 곳으로: 아직 받은 것이 없을 때의 모양만 본다
    @SpringBootTest(properties = {"warpluck.ai.api-key=", "warpluck.endgame.hoyolab-url=http://127.0.0.1:9", "warpluck.wuwa-income.notice-url=http://127.0.0.1:9", "warpluck.hoyo-income.hoyolab-url=http://127.0.0.1:9", "warpluck.ggst-news.enabled=false",
            "warpluck.broadcasts.enabled=false", "warpluck.limbus.enabled=false", "warpluck.enka.enabled=false", "warpluck.codes.enabled=false",
            "warpluck.bluearchive.enabled=false", "warpluck.ggst.enabled=false"})
    @AutoConfigureMockMvc
    class TurnedOn {

        @Autowired
        private MockMvc mockMvc;

        @Test
        void answersForGenshinToo() throws Exception {
            mockMvc.perform(get("/api/games/genshin/income"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.game").value("genshin"))
                    .andExpect(jsonPath("$.currency").value("원석"))
                    .andExpect(jsonPath("$.ticket").value("뒤얽힌 인연"))
                    .andExpect(jsonPath("$.pullCost").value(160))
                    .andExpect(jsonPath("$.versions").isArray())
                    .andExpect(jsonPath("$.stale").isBoolean());
        }

        @Test
        void answersForZenlessToo() throws Exception {
            mockMvc.perform(get("/api/games/zzz/income"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.game").value("zzz"))
                    .andExpect(jsonPath("$.currency").value("폴리크롬"))
                    .andExpect(jsonPath("$.ticket").value("기밀 마스터 테이프"))
                    .andExpect(jsonPath("$.pullCost").value(160))
                    .andExpect(jsonPath("$.versions").isArray());
        }

        @Test
        void answersForWutheringWavesToo() throws Exception {
            mockMvc.perform(get("/api/games/wuwa/income"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.game").value("wuwa"))
                    .andExpect(jsonPath("$.currency").value("별의 소리"))
                    .andExpect(jsonPath("$.ticket").value("금빛 파도의 무늬"))
                    .andExpect(jsonPath("$.pullCost").value(160))
                    .andExpect(jsonPath("$.versions").isArray())
                    .andExpect(jsonPath("$.stale").isBoolean());
        }

        @Test
        void answersWithTheRulesEvenBeforeTheNoticesAreRead() throws Exception {
            mockMvc.perform(get("/api/games/starrail/income"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.game").value("starrail"))
                    .andExpect(jsonPath("$.currency").value("성옥"))
                    .andExpect(jsonPath("$.ticket").value("별의 궤도 전용티켓"))
                    .andExpect(jsonPath("$.pullCost").value(160))
                    .andExpect(jsonPath("$.reset.offsetHours").value(8))
                    .andExpect(jsonPath("$.reset.hour").value(4))
                    .andExpect(jsonPath("$.reset.weekday").value(1))
                    .andExpect(jsonPath("$.versions").isArray())
                    .andExpect(jsonPath("$.stale").isBoolean());
        }

        @Test
        void silverPalaceAnswersFromTheNoticesWrittenDownWithoutAskingOutside() throws Exception {
            mockMvc.perform(get("/api/games/silverpalace/income"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.game").value("silverpalace"))
                    .andExpect(jsonPath("$.currency").value("리액터 결정"))
                    .andExpect(jsonPath("$.pullCost").value(160))
                    .andExpect(jsonPath("$.versions[0].version").value("1.0"))
                    .andExpect(jsonPath("$.versions[0].upcoming").value(false))
                    .andExpect(jsonPath("$.stale").value(false));
        }

        @Test
        void otherGamesAreNotSupportedYet() throws Exception {
            for (String game : new String[] {"zenless", "bluearchive", "limbus", "nope", "STARRAIL"}) {
                mockMvc.perform(get("/api/games/" + game + "/income"))
                        .andExpect(status().isNotFound())
                        .andExpect(jsonPath("$.detail").value("버전 재화 계산을 지원하지 않는 게임이에요."));
            }
        }

        @Test
        void onlyReadsAreAllowed() throws Exception {
            mockMvc.perform(post("/api/games/starrail/income")).andExpect(status().isMethodNotAllowed());
        }
    }
}
