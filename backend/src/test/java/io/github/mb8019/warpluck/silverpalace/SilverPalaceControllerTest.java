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
    }
}
