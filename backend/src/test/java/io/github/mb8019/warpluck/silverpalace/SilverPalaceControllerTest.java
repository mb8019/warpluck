package io.github.mb8019.warpluck.silverpalace;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

class SilverPalaceControllerTest {

    @Nested
    @SpringBootTest(properties = {"warpluck.ai.api-key=", "warpluck.silverpalace.enabled=false", "warpluck.eternalreturn.enabled=false",
            "warpluck.limbus.enabled=false", "warpluck.enka.enabled=false", "warpluck.codes.enabled=false", "warpluck.bluearchive.enabled=false",
            "warpluck.ggst.enabled=false"})
    @AutoConfigureMockMvc
    class TurnedOff {

        @Autowired
        private MockMvc mockMvc;

        @Test
        void saysItIsUnavailable() throws Exception {
            mockMvc.perform(get("/api/silverpalace/codes"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.detail").value("지금은 실버 팰리스 리딤코드를 볼 수 없어요."));
        }

        @Test
        void stillCalculatesBecauseThatNeedsNothingFromOutside() throws Exception {
            mockMvc.perform(get("/api/silverpalace/plan")).andExpect(status().isOk());
            mockMvc.perform(post("/api/silverpalace/luck").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"stacks\":[{\"kind\":\"LIMITED_CHARACTER\",\"pickups\":[40],\"current\":3}]}"))
                    .andExpect(status().isOk());
        }
    }

    @Nested
    // 설정 파일의 목록 대신 먼 뒤에 끝나는 코드 하나를 넣어 모양을 본다 (설정의 진짜 코드는 날짜가 지나면 사라진다)
    @SpringBootTest(properties = {"warpluck.ai.api-key=", "warpluck.eternalreturn.enabled=false", "warpluck.limbus.enabled=false",
            "warpluck.enka.enabled=false", "warpluck.codes.enabled=false", "warpluck.bluearchive.enabled=false", "warpluck.ggst.enabled=false",
            "warpluck.silverpalace.codes[0].code=testcode2099", "warpluck.silverpalace.codes[0].rewards[0]=리액터 결정 60",
            "warpluck.silverpalace.codes[0].expires-at=2099-12-31T23:59:00+09:00",
            "warpluck.silverpalace.codes[0].notice-url=https://silverpalace.elementagames.com/ko-kr/newsDetail?id=1",
            "warpluck.silverpalace.codes[1].code=OLDCODE2020", "warpluck.silverpalace.codes[1].expires-at=2020-01-01T00:00:00Z"})
    @AutoConfigureMockMvc
    class TurnedOn {

        @Autowired
        private MockMvc mockMvc;

        @Test
        void answersWithTheSameShapeAsOtherCodeLists() throws Exception {
            mockMvc.perform(get("/api/silverpalace/codes"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.game").value("silverpalace"))
                    .andExpect(jsonPath("$.supported").value(true))
                    .andExpect(jsonPath("$.stale").value(false))
                    .andExpect(jsonPath("$.checkedAt").isNotEmpty())
                    .andExpect(jsonPath("$.codes.length()").value(1))
                    .andExpect(jsonPath("$.codes[0].code").value("TESTCODE2099"))
                    .andExpect(jsonPath("$.codes[0].rewards[0]").value("리액터 결정 60"))
                    .andExpect(jsonPath("$.codes[0].redeemUrl").value("https://silverpalace.elementagames.com/special/gift/"))
                    .andExpect(jsonPath("$.codes[0].expiresAt").value("2099-12-31T14:59:00Z"))
                    .andExpect(jsonPath("$.codes[0].noticeUrl").value("https://silverpalace.elementagames.com/ko-kr/newsDetail?id=1"));
        }

        @Test
        void onlyReads() throws Exception {
            mockMvc.perform(post("/api/silverpalace/codes")).andExpect(status().isMethodNotAllowed());
        }
    
        @Test
        void calculatesLuckFromTheNumbersTypedIn() throws Exception {
            mockMvc.perform(post("/api/silverpalace/luck").contentType(MediaType.APPLICATION_JSON).content("""
                            {"stacks":[{"kind":"STANDARD_CHARACTER","pickups":[],"current":0},
                                       {"kind":"LIMITED_CHARACTER","pickups":[41,100,7],"current":57}]}"""))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.stacks.length()").value(2))
                    .andExpect(jsonPath("$.stacks[0].kind").value("LIMITED_CHARACTER"))
                    .andExpect(jsonPath("$.stacks[0].label").value("기간 한정 공연"))
                    .andExpect(jsonPath("$.stacks[0].target").value("한정 5성 캐릭터"))
                    .andExpect(jsonPath("$.stacks[0].weapon").value(false))
                    .andExpect(jsonPath("$.stacks[0].hardPity").value(100))
                    .andExpect(jsonPath("$.stacks[0].baseRate").value(0.004))
                    .andExpect(jsonPath("$.stacks[0].officialRate").value(0.014))
                    .andExpect(jsonPath("$.stacks[0].rampStart").value(66))
                    .andExpect(jsonPath("$.stacks[0].pickups").value(3))
                    .andExpect(jsonPath("$.stacks[0].current").value(57))
                    .andExpect(jsonPath("$.stacks[0].luck.fiveStarCount").value(3))
                    .andExpect(jsonPath("$.stacks[0].luck.pulls").value(205))
                    .andExpect(jsonPath("$.stacks[0].luck.averagePity").value(49.3))
                    .andExpect(jsonPath("$.stacks[0].luck.expectedAveragePity").value(67.1))
                    .andExpect(jsonPath("$.stacks[1].label").value("상설 공연"))
                    .andExpect(jsonPath("$.stacks[1].luck").doesNotExist())
                    .andExpect(jsonPath("$.overall.topPercent").isNumber())
                    // 종합에 쓰는 내부 점수는 응답에 넣지 않는다
                    .andExpect(jsonPath("$.overall.score").doesNotExist())
                    .andExpect(jsonPath("$.stacks[0].luck.rawTopPercent").doesNotExist());
        }

        @Test
        void explainsBadLuckInputInKorean() throws Exception {
            mockMvc.perform(post("/api/silverpalace/luck").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"stacks\":[{\"kind\":\"LIMITED_CHARACTER\",\"pickups\":[250],\"current\":0}]}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail").value("기간 한정 공연에서 나온 횟수는 1~100 사이로 넣어 주세요."));
            mockMvc.perform(post("/api/silverpalace/luck").contentType(MediaType.APPLICATION_JSON).content("{\"stacks\":"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail").value("요청 값이 올바르지 않아요."));
            for (String odd : new String[] {"{}", "null", "[]", "\"x\"", "{\"stacks\":{}}", "{\"stacks\":[1]}", "{\"stacks\":[null]}",
                    "{\"stacks\":[{\"kind\":\"LIMITED_CHARACTER\",\"pickups\":[\"many\"],\"current\":0}]}",
                    "{\"stacks\":[{\"kind\":\"LIMITED_CHARACTER\",\"pickups\":[99999999999999999999],\"current\":0}]}",
                    "{\"stacks\":[{\"kind\":\"LIMITED_CHARACTER\",\"pickups\":{\"a\":1},\"current\":0}]}",
                    "{\"stacks\":[{\"kind\":\"\\u0000\",\"pickups\":[5],\"current\":0}]}",
                    "{\"stacks\":[{\"kind\":[\"LIMITED_CHARACTER\"],\"pickups\":[5],\"current\":0}]}"}) {
                mockMvc.perform(post("/api/silverpalace/luck").contentType(MediaType.APPLICATION_JSON).content(odd))
                        .andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.detail").isNotEmpty());
            }
            // 소수는 정수로 읽는다 (다른 계산 API와 같다): 1.5 → 1
            mockMvc.perform(post("/api/silverpalace/luck").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"stacks\":[{\"kind\":\"LIMITED_CHARACTER\",\"pickups\":[1.5],\"current\":0}]}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.stacks[0].luck.pulls").value(1));
            mockMvc.perform(post("/api/silverpalace/luck").contentType(MediaType.TEXT_PLAIN).content("hello")).andExpect(status().is4xxClientError());
            mockMvc.perform(get("/api/silverpalace/luck")).andExpect(status().isMethodNotAllowed());
        }

        @Test
        void plansWithTheSameShapeAsOtherGames() throws Exception {
            mockMvc.perform(get("/api/silverpalace/plan"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.game").value("silverpalace"))
                    .andExpect(jsonPath("$.banner").value("LIMITED_CHARACTER"))
                    .andExpect(jsonPath("$.label").value("기간 한정 공연"))
                    .andExpect(jsonPath("$.pity").value(0))
                    .andExpect(jsonPath("$.copies").value(1))
                    .andExpect(jsonPath("$.pulls").value(100))
                    .andExpect(jsonPath("$.chance").value(1.0))
                    .andExpect(jsonPath("$.worstPulls").value(100))
                    .andExpect(jsonPath("$.hardPity").value(100))
                    .andExpect(jsonPath("$.guaranteeAfterMiss").value(false))
                    .andExpect(jsonPath("$.needed.length()").value(4))
                    .andExpect(jsonPath("$.curve").isNotEmpty())
                    .andExpect(jsonPath("$.banners.length()").value(2))
                    .andExpect(jsonPath("$.banners[1].key").value("LIMITED_WEAPON"))
                    .andExpect(jsonPath("$.banners[1].maxPity").value(79));
            mockMvc.perform(get("/api/silverpalace/plan?banner=LIMITED_WEAPON&pity=10&copies=2&pulls=60"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.banner").value("LIMITED_WEAPON"))
                    .andExpect(jsonPath("$.pulls").value(60))
                    .andExpect(jsonPath("$.worstPulls").value(150));
        }

        @Test
        void explainsBadPlanInputInKorean() throws Exception {
            mockMvc.perform(get("/api/silverpalace/plan?pity=100"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail").value("지금 스택은 0~99 사이로 넣어 주세요."));
            mockMvc.perform(get("/api/silverpalace/plan?banner=STANDARD_CHARACTER"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail").value("이 배너는 뽑기 계획을 계산하지 않아요."));
            for (String odd : new String[] {"pity=abc", "copies=1.5", "pulls=99999999999", "pulls=-1", "copies=0", "copies=8", "pity=-1",
                    "banner=%00", "banner=" + "A".repeat(5000), "pulls=2001"}) {
                mockMvc.perform(get("/api/silverpalace/plan?" + odd))
                        .andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.detail").isNotEmpty());
            }
            mockMvc.perform(post("/api/silverpalace/plan")).andExpect(status().isMethodNotAllowed());
        }
    }
}
