package io.github.mb8019.warpluck.account;

import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import jakarta.servlet.http.Cookie;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** 디스코드 앱 설정을 넣지 않은 서버(기본): 로그인이 꺼져 있고 사이트의 다른 것은 그대로 돈다 */
@SpringBootTest(properties = {"warpluck.ai.api-key=", "warpluck.limbus.enabled=false", "warpluck.enka.enabled=false", "warpluck.codes.enabled=false"})
@AutoConfigureMockMvc
class AccountOffTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AccountStore store;

    @Test
    void saysLoginIsOffAndSendsLoginAttemptsBack() throws Exception {
        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.user").value(nullValue()));
        // 주소를 직접 열어도 디스코드로 보내지 않는다. 사이트 주소는 요청의 호스트로 만든다 (도메인이면 https)
        mockMvc.perform(get("/api/auth/discord/login").param("page", "wuwa/codes").header("Host", "warpluck.example.com"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "https://warpluck.example.com/?login=off#wuwa/codes"))
                .andExpect(header().doesNotExist("Set-Cookie"));
        mockMvc.perform(get("/api/auth/discord/callback").param("code", "abc").param("state", "x").header("Host", "localhost:8000"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "http://localhost:8000/?login=off"));
        mockMvc.perform(post("/api/auth/logout")).andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(false));
    }

    @Test
    void doesNotAcceptAnOldLoginWhileOff() throws Exception {
        // 켜져 있을 때 로그인한 쿠키가 남아 있어도(설정을 뺀 뒤) 쓸 수 없다
        Instant now = Instant.now();
        Account account = store.login(new DiscordOAuth.DiscordUser("900000000000000099", "예전 로그인", null, null), now);
        String token = Sessions.randomToken();
        store.addSession(account.id(), Sessions.hash(token), now, now.plus(1, ChronoUnit.DAYS));
        Cookie cookie = new Cookie(Sessions.COOKIE, token);
        mockMvc.perform(get("/api/auth/me").cookie(cookie)).andExpect(jsonPath("$.user").value(nullValue()));
        mockMvc.perform(get("/api/account").cookie(cookie)).andExpect(status().isUnauthorized());
        mockMvc.perform(put("/api/account/codes").cookie(cookie).contentType(MediaType.APPLICATION_JSON).content("{\"game\":\"wuwa\",\"code\":\"A\",\"used\":true}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/account").cookie(cookie)).andExpect(status().isUnauthorized());
        store.delete(account.id());
    }
}
