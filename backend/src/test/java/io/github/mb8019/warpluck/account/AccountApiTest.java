package io.github.mb8019.warpluck.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import jakarta.servlet.http.Cookie;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;

import io.github.mb8019.warpluck.account.DiscordOAuth.DiscordUser;
import io.github.mb8019.warpluck.gacha.FetchResult;
import io.github.mb8019.warpluck.gacha.GachaRecord;
import io.github.mb8019.warpluck.gacha.KuroGachaClient;
import io.github.mb8019.warpluck.gacha.KuroLink;
import io.github.mb8019.warpluck.game.Game;

/** 디스코드로 로그인한 계정의 흐름 전체: 로그인, 사용완료 표시, UID 넣기, 로그아웃, 계정 지우기. 디스코드 대신 정해 둔 사람을 돌려준다 */
@SpringBootTest(properties = {"warpluck.ai.api-key=", "warpluck.limbus.enabled=false", "warpluck.enka.enabled=false", "warpluck.codes.enabled=false",
        "warpluck.hoyo.requests-per-minute=100", "warpluck.uid-misses-per-hour=1000",
        "warpluck.account.discord-client-id=123456789012345678", "warpluck.account.discord-client-secret=test_secret_0123456789abcdef",
        "warpluck.account.site-url=https://warpluck.test", "warpluck.account.logins-per-minute=100000"})
@AutoConfigureMockMvc
class AccountApiTest {

    private static final String SITE = "https://warpluck.test";
    private static final String CALLBACK = SITE + "/api/auth/discord/callback";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcClient jdbc;

    /** 주소 만들기는 실제 코드 그대로, 디스코드에 묻는 것만 정해 둔 답으로 바꾼다 */
    @MockitoSpyBean
    private DiscordOAuth discord;

    /** 실제 저장 그대로 (한 테스트에서만 로그인을 적지 못하게 한다) */
    @MockitoSpyBean
    private AccountStore store;

    @MockitoBean
    private KuroGachaClient kuro;

    /** 로그인을 시작해서 확인 값 쿠키와 디스코드로 가는 주소를 받는다 */
    private MvcResult startLogin(String page) throws Exception {
        return mockMvc.perform(get("/api/auth/discord/login").param("page", page))
                .andExpect(status().isFound())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn();
    }

    private static String queryValue(String url, String name) {
        for (String pair : URI.create(url).getRawQuery().split("&")) {
            String[] parts = pair.split("=", 2);
            if (parts[0].equals(name)) {
                return URLDecoder.decode(parts.length > 1 ? parts[1] : "", StandardCharsets.UTF_8);
            }
        }
        return null;
    }

    /** 끝까지 로그인해서 로그인 쿠키를 받는다 */
    private Cookie login(String discordId, String name) throws Exception {
        doReturn(Optional.of(new DiscordUser(discordId, name, null, null))).when(discord).user(eq("code-" + discordId), eq(CALLBACK));
        MvcResult started = startLogin("wuwa/codes");
        String state = queryValue(started.getResponse().getHeader("Location"), "state");
        MvcResult done = mockMvc.perform(get("/api/auth/discord/callback").param("code", "code-" + discordId).param("state", state)
                        .cookie(started.getResponse().getCookie(AuthController.LOGIN_COOKIE)))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", SITE + "/?login=ok#wuwa/codes"))
                .andReturn();
        Cookie session = done.getResponse().getCookie(Sessions.COOKIE);
        assertThat(session).isNotNull();
        return session;
    }

    @Test
    void sendsTheBrowserToDiscordWithAOneTimeCheckValue() throws Exception {
        MvcResult started = startLogin("wuwa/codes");
        String location = started.getResponse().getHeader("Location");
        assertThat(location).startsWith("https://discord.com/oauth2/authorize?");
        assertThat(queryValue(location, "client_id")).isEqualTo("123456789012345678");
        assertThat(queryValue(location, "response_type")).isEqualTo("code");
        // 계정 번호와 이름만 청한다 (이메일·서버 목록은 청하지 않는다)
        assertThat(queryValue(location, "scope")).isEqualTo("identify");
        assertThat(queryValue(location, "redirect_uri")).isEqualTo(CALLBACK);
        assertThat(location).doesNotContain("test_secret");
        String state = queryValue(location, "state");
        assertThat(state).matches("[A-Za-z0-9_-]{43}\\.wuwa/codes");
        Cookie cookie = started.getResponse().getCookie(AuthController.LOGIN_COOKIE);
        assertThat(cookie.getValue()).isEqualTo(state);
        assertThat(cookie.isHttpOnly()).isTrue();
        assertThat(cookie.getSecure()).isTrue();
        assertThat(cookie.getPath()).isEqualTo("/api/auth");
        assertThat(cookie.getAttribute("SameSite")).isEqualTo("Lax");
        // 확인 값은 매번 다르다
        assertThat(queryValue(startLogin("wuwa/codes").getResponse().getHeader("Location"), "state")).isNotEqualTo(state);
    }

    @Test
    void ignoresAReturnPageThatIsNotShapedLikeOne() throws Exception {
        for (String page : List.of("//evil.example", "wuwa/codes?x=1", "a".repeat(41), "한글", "#x")) {
            String state = queryValue(startLogin(page).getResponse().getHeader("Location"), "state");
            assertThat(state).as(page).matches("[A-Za-z0-9_-]{43}\\.");
        }
    }

    @Test
    void logsInAndRemembersTheBrowser() throws Exception {
        mockMvc.perform(get("/api/auth/me"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.user").value(nullValue()));
        Cookie session = login("900000000000000001", "민수");
        assertThat(session.isHttpOnly()).isTrue();
        assertThat(session.getSecure()).isTrue();
        assertThat(session.getPath()).isEqualTo("/");
        assertThat(session.getAttribute("SameSite")).isEqualTo("Lax");
        assertThat(session.getMaxAge()).isEqualTo(90 * 24 * 3600);
        mockMvc.perform(get("/api/auth/me").cookie(session))
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.user.name").value("민수"));
        // DB에는 쿠키 값이 아니라 해시만 있다
        List<String> hashes = jdbc.sql("select token_hash from account_session").query(String.class).list();
        assertThat(hashes).doesNotContain(session.getValue()).contains(Sessions.hash(session.getValue()));
        // 다시 로그인하면 같은 계정이고, 이름은 디스코드의 지금 이름으로 바뀐다
        Cookie again = login("900000000000000001", "민수(본계)");
        mockMvc.perform(get("/api/auth/me").cookie(again)).andExpect(jsonPath("$.user.name").value("민수(본계)"));
        assertThat(jdbc.sql("select count(*) from account where discord_id = '900000000000000001'").query(Integer.class).single()).isEqualTo(1);
    }

    @Test
    void refusesALoginThisBrowserDidNotStart() throws Exception {
        MvcResult started = startLogin("wuwa/codes");
        Cookie cookie = started.getResponse().getCookie(AuthController.LOGIN_COOKIE);
        String state = queryValue(started.getResponse().getHeader("Location"), "state");
        // 쿠키가 없다 (다른 브라우저에서 만든 링크를 열었다)
        mockMvc.perform(get("/api/auth/discord/callback").param("code", "abc").param("state", state))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", SITE + "/?login=expired"));
        // 확인 값이 다르다
        String other = queryValue(startLogin("wuwa/codes").getResponse().getHeader("Location"), "state");
        MvcResult refused = mockMvc.perform(get("/api/auth/discord/callback").param("code", "abc").param("state", other).cookie(cookie))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", SITE + "/?login=expired#wuwa/codes"))
                .andReturn();
        assertThat(refused.getResponse().getCookie(Sessions.COOKIE)).isNull();
        // 확인 값 쿠키는 지운다
        assertThat(refused.getResponse().getCookie(AuthController.LOGIN_COOKIE).getMaxAge()).isZero();
        // 확인 값이 없다
        mockMvc.perform(get("/api/auth/discord/callback").param("code", "abc").cookie(cookie))
                .andExpect(header().string("Location", SITE + "/?login=expired#wuwa/codes"));
        verify(discord, never()).user(eq("abc"), anyString());
    }

    @Test
    void comesBackWithAReasonWhenLoginDoesNotFinish() throws Exception {
        MvcResult started = startLogin("genshin/luck");
        Cookie cookie = started.getResponse().getCookie(AuthController.LOGIN_COOKIE);
        String state = queryValue(started.getResponse().getHeader("Location"), "state");
        // 동의 화면에서 취소했다
        mockMvc.perform(get("/api/auth/discord/callback").param("error", "access_denied").param("state", state).cookie(cookie))
                .andExpect(header().string("Location", SITE + "/?login=cancelled#genshin/luck"));
        // 코드가 이상하다 (디스코드에 묻지 않는다)
        mockMvc.perform(get("/api/auth/discord/callback").param("code", "a b\u0000").param("state", state).cookie(cookie))
                .andExpect(header().string("Location", SITE + "/?login=failed#genshin/luck"));
        mockMvc.perform(get("/api/auth/discord/callback").param("code", "x".repeat(201)).param("state", state).cookie(cookie))
                .andExpect(header().string("Location", SITE + "/?login=failed#genshin/luck"));
        // 디스코드가 거절했다
        doReturn(Optional.empty()).when(discord).user(eq("refused"), eq(CALLBACK));
        MvcResult failed = mockMvc.perform(get("/api/auth/discord/callback").param("code", "refused").param("state", state).cookie(cookie))
                .andExpect(header().string("Location", SITE + "/?login=failed#genshin/luck"))
                .andReturn();
        assertThat(failed.getResponse().getCookie(Sessions.COOKIE)).isNull();
    }

    @Test
    void keepsUsedMarksPerAccount() throws Exception {
        Cookie minsu = login("900000000000000002", "민수");
        Cookie jiho = login("900000000000000003", "지호");
        mockMvc.perform(get("/api/account").cookie(minsu))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.name").value("민수"))
                .andExpect(jsonPath("$.codes").isEmpty())
                .andExpect(jsonPath("$.players").isEmpty());
        use(minsu, "wuwa", "NEWFEDERATION", true).andExpect(jsonPath("$.codes.wuwa", contains("NEWFEDERATION")));
        use(minsu, "wuwa", "MECHREADY", true).andExpect(jsonPath("$.codes.wuwa", contains("NEWFEDERATION", "MECHREADY")));
        use(minsu, "bluearchive", "쿠폰2026", true).andExpect(jsonPath("$.codes.bluearchive", contains("쿠폰2026")));
        // 다시 체크하면 가장 나중 것이 된다. 풀면 빠진다
        use(minsu, "wuwa", "NEWFEDERATION", true).andExpect(jsonPath("$.codes.wuwa", contains("MECHREADY", "NEWFEDERATION")));
        use(minsu, "wuwa", "MECHREADY", false).andExpect(jsonPath("$.codes.wuwa", contains("NEWFEDERATION")));
        // 없는 것을 풀어도 된다
        use(minsu, "wuwa", "NEVERUSED", false).andExpect(status().isOk());
        // 다른 계정에는 보이지 않는다
        mockMvc.perform(get("/api/account").cookie(jiho)).andExpect(jsonPath("$.codes").isEmpty());
        use(jiho, "wuwa", "MECHREADY", true).andExpect(jsonPath("$.codes.wuwa", contains("MECHREADY")));
        mockMvc.perform(get("/api/account").cookie(minsu))
                .andExpect(jsonPath("$.codes.wuwa", contains("NEWFEDERATION")))
                .andExpect(jsonPath("$.codes.bluearchive", contains("쿠폰2026")));
    }

    private org.springframework.test.web.servlet.ResultActions use(Cookie session, String game, String code, boolean used) throws Exception {
        return mockMvc.perform(put("/api/account/codes").cookie(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"game\":\"" + game + "\",\"code\":\"" + code + "\",\"used\":" + used + "}"));
    }

    @Test
    void addsTheMarksOfThisBrowserWithoutLosingTheAccountOnes() throws Exception {
        Cookie session = login("900000000000000004", "합치기");
        use(session, "wuwa", "A1", true);
        use(session, "wuwa", "B2", true);
        mockMvc.perform(post("/api/account/codes/merge").cookie(session).contentType(MediaType.APPLICATION_JSON)
                        // 이미 있는 것(B2), 새것(C3, D4), 모양이 틀린 것(빈칸, 너무 긴 것, 널), 모양이 틀린 게임
                        .content("{\"codes\":{\"wuwa\":[\"B2\",\"C3\",\"has space\",\"" + "x".repeat(61) + "\",null,\"D4\"],"
                                + "\"genshin\":[\"G1\"],\"BAD GAME\":[\"Z9\"],\"zzz\":null}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.codes.wuwa", contains("A1", "B2", "C3", "D4")))
                .andExpect(jsonPath("$.codes.genshin", contains("G1")))
                .andExpect(jsonPath("$.codes.length()").value(2));
        // 한 번 더 보내도 그대로다
        mockMvc.perform(post("/api/account/codes/merge").cookie(session).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"codes\":{\"wuwa\":[\"D4\",\"A1\"]}}"))
                .andExpect(jsonPath("$.codes.wuwa", contains("A1", "B2", "C3", "D4")));
        mockMvc.perform(post("/api/account/codes/merge").cookie(session).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.codes.wuwa", hasSize(4)));
    }

    @Test
    void countsMergesApartFromSingleMarks() throws Exception {
        Cookie session = login("900000000000000014", "자주 합치기");
        // 합치기는 한 번에 많은 줄을 쓸 수 있어서 1분에 10번까지다
        for (int i = 0; i < 10; i++) {
            mockMvc.perform(post("/api/account/codes/merge").cookie(session).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"codes\":{\"wuwa\":[\"M" + i + "\"]}}")).andExpect(status().isOk());
        }
        mockMvc.perform(post("/api/account/codes/merge").cookie(session).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"codes\":{\"wuwa\":[\"LATE\"]}}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.detail").value("요청이 너무 많아요. 1분 뒤에 다시 시도해 주세요."));
        // 표시 하나씩은 따로 세서 계속 된다
        use(session, "wuwa", "ONE", true).andExpect(status().isOk()).andExpect(jsonPath("$.codes.wuwa", hasSize(11)));
    }

    @Test
    void comesBackToTheSiteWhenTheLoginCannotBeStored() throws Exception {
        doReturn(Optional.of(new DiscordUser("900000000000000015", "저장 실패", null, null))).when(discord).user(eq("code-fail"), eq(CALLBACK));
        doThrow(new IllegalStateException("db is away")).when(store).login(eq(new DiscordUser("900000000000000015", "저장 실패", null, null)), any());
        MvcResult started = startLogin("wuwa/codes");
        MvcResult done = mockMvc.perform(get("/api/auth/discord/callback").param("code", "code-fail")
                        .param("state", queryValue(started.getResponse().getHeader("Location"), "state"))
                        .cookie(started.getResponse().getCookie(AuthController.LOGIN_COOKIE)))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", SITE + "/?login=failed#wuwa/codes"))
                .andReturn();
        // 오류 화면 대신 사이트로 돌아가고, 로그인 쿠키는 주지 않고 확인 값 쿠키는 지운다
        assertThat(done.getResponse().getCookie(Sessions.COOKIE)).isNull();
        assertThat(done.getResponse().getCookie(AuthController.LOGIN_COOKIE).getMaxAge()).isZero();
    }

    @Test
    void keepsOnlyTheLatestMarksOfAGame() throws Exception {
        Cookie session = login("900000000000000005", "많이");
        String many = IntStream.rangeClosed(1, 250).mapToObj(i -> "\"C%03d\"".formatted(i)).collect(Collectors.joining(","));
        // 브라우저가 기억하는 수(200)보다 많이 보내면 최근 것만 받는다
        mockMvc.perform(post("/api/account/codes/merge").cookie(session).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"codes\":{\"wuwa\":[" + many + "]}}"))
                .andExpect(jsonPath("$.codes.wuwa", hasSize(200)))
                .andExpect(jsonPath("$.codes.wuwa[0]").value("C051"))
                .andExpect(jsonPath("$.codes.wuwa[199]").value("C250"));
        // 하나를 더 체크하면 가장 오래된 것이 빠진다
        use(session, "wuwa", "NEWEST", true)
                .andExpect(jsonPath("$.codes.wuwa", hasSize(200)))
                .andExpect(jsonPath("$.codes.wuwa[0]").value("C052"))
                .andExpect(jsonPath("$.codes.wuwa[199]").value("NEWEST"));
    }

    @Test
    void refusesOddInputWithoutBreaking() throws Exception {
        Cookie session = login("900000000000000006", "이상한 입력");
        for (String body : List.of(
                "{\"game\":\"wuwa\",\"code\":\"A\\u0000B\",\"used\":true}",
                "{\"game\":\"wuwa\",\"code\":\"has space\",\"used\":true}",
                "{\"game\":\"wuwa\",\"code\":\"\",\"used\":true}",
                "{\"game\":\"wuwa\",\"code\":\"" + "x".repeat(61) + "\",\"used\":true}",
                "{\"game\":\"wuwa\",\"code\":\"\\ud83d\",\"used\":true}",
                "{\"game\":\"WUWA\",\"code\":\"A\",\"used\":true}",
                "{\"game\":\"" + "g".repeat(21) + "\",\"code\":\"A\",\"used\":true}",
                "{\"game\":null,\"code\":\"A\",\"used\":true}",
                "{\"code\":\"A\",\"used\":true}")) {
            mockMvc.perform(put("/api/account/codes").cookie(session).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(result -> assertThat(JsonPath.<String>read(result.getResponse().getContentAsString(StandardCharsets.UTF_8), "$.detail"))
                            .as(body).isEqualTo("표시할 수 없는 코드예요."));
        }
        // 모양이 틀린 요청 (체크할지 풀지가 빠진 것도)
        for (String body : List.of("[]", "\"x\"", "{\"game\":[1],\"code\":{}}", "{\"game\":\"wuwa\",\"code\":\"A\"}", "{}", "not json", "")) {
            mockMvc.perform(put("/api/account/codes").cookie(session).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail").value("요청 값이 올바르지 않아요."));
        }
        mockMvc.perform(put("/api/account/codes").cookie(session).contentType(MediaType.TEXT_PLAIN).content("x"))
                .andExpect(status().isUnsupportedMediaType());
        mockMvc.perform(post("/api/account/codes").cookie(session).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isMethodNotAllowed());
        // 합치기: 너무 많이 실은 요청은 거절한다
        String tooManyCodes = IntStream.rangeClosed(1, 401).mapToObj(i -> "\"C" + i + "\"").collect(Collectors.joining(","));
        mockMvc.perform(post("/api/account/codes/merge").cookie(session).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"codes\":{\"wuwa\":[" + tooManyCodes + "]}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("표시가 너무 많아요."));
        String tooManyGames = IntStream.rangeClosed(1, 41).mapToObj(i -> "\"g" + "abcdefghijklmnopqrstuvwxyz".charAt(i % 26) + "abcdefghijklmnopqrstuvwxyz".charAt(i / 26) + "\":[\"A\"]")
                .collect(Collectors.joining(","));
        mockMvc.perform(post("/api/account/codes/merge").cookie(session).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"codes\":{" + tooManyGames + "}}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/account/codes/merge").cookie(session).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"codes\":{\"wuwa\":\"A\"}}"))
                .andExpect(status().isBadRequest());
        // 표시를 둘 수 있는 게임 수를 넘으면 받지 않는다 (이미 표시가 있는 게임은 된다)
        for (int i = 0; i < AccountStore.MAX_GAMES; i++) {
            use(session, "game" + "abcdefghijklmnopqrstuvwxyz".charAt(i), "A", true).andExpect(status().isOk());
        }
        use(session, "onemore", "A", true).andExpect(status().isBadRequest());
        use(session, "gamea", "B", true).andExpect(status().isOk());
        mockMvc.perform(get("/api/account").cookie(session)).andExpect(jsonPath("$.codes.length()").value(AccountStore.MAX_GAMES));
    }

    @Test
    void needsALoginForAccountThings() throws Exception {
        String message = "로그인이 풀렸어요. 다시 로그인해 주세요.";
        mockMvc.perform(get("/api/account")).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.detail").value(message));
        mockMvc.perform(put("/api/account/codes").contentType(MediaType.APPLICATION_JSON).content("{\"game\":\"wuwa\",\"code\":\"A\",\"used\":true}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/account/codes/merge").contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/account")).andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/account/players/wuwa/500123456")).andExpect(status().isUnauthorized());
        // 모양이 틀리거나 없는 쿠키 값
        for (String value : List.of("x", "a".repeat(43), "a".repeat(5000), "../../etc")) {
            mockMvc.perform(get("/api/account").cookie(new Cookie(Sessions.COOKIE, value))).andExpect(status().isUnauthorized());
            mockMvc.perform(get("/api/auth/me").cookie(new Cookie(Sessions.COOKIE, value)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.user").value(nullValue()));
        }
    }

    @Test
    void logsOutOnlyThisBrowser() throws Exception {
        Cookie phone = login("900000000000000007", "두 기기");
        Cookie desktop = login("900000000000000007", "두 기기");
        use(phone, "wuwa", "SHARED", true);
        // 다른 기기에서도 같은 표시가 보인다
        mockMvc.perform(get("/api/account").cookie(desktop)).andExpect(jsonPath("$.codes.wuwa", contains("SHARED")));
        MvcResult out = mockMvc.perform(post("/api/auth/logout").cookie(phone))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.user").value(nullValue()))
                .andReturn();
        assertThat(out.getResponse().getCookie(Sessions.COOKIE).getMaxAge()).isZero();
        // 로그아웃한 쿠키는 다시 쓸 수 없다. 다른 기기는 그대로다
        mockMvc.perform(get("/api/account").cookie(phone)).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/account").cookie(desktop)).andExpect(status().isOk());
        // 로그인하지 않은 채 로그아웃해도 된다. 로그인 쿠키를 가져오지 않은 요청에는 지우는 쿠키도 주지 않는다
        // (다른 사이트가 시킨 요청에는 쿠키가 안 붙는다: 그런 요청으로 남을 로그아웃시키지 못한다)
        MvcResult anonymous = mockMvc.perform(post("/api/auth/logout")).andExpect(status().isOk()).andReturn();
        assertThat(anonymous.getResponse().getHeaders("Set-Cookie")).isEmpty();
        // 망가진 쿠키를 가져왔으면 지워 준다
        MvcResult broken = mockMvc.perform(post("/api/auth/logout").cookie(new Cookie(Sessions.COOKIE, "broken"))).andExpect(status().isOk()).andReturn();
        assertThat(broken.getResponse().getCookie(Sessions.COOKIE).getMaxAge()).isZero();
        mockMvc.perform(get("/api/auth/logout")).andExpect(status().isMethodNotAllowed());
    }

    @Test
    void forgetsALoginAfterItsTime() throws Exception {
        Cookie session = login("900000000000000008", "기한");
        mockMvc.perform(get("/api/account").cookie(session)).andExpect(status().isOk());
        jdbc.sql("update account_session set expires_at = :past where token_hash = :hash")
                .param("past", java.time.OffsetDateTime.now().minusSeconds(1)).param("hash", Sessions.hash(session.getValue()))
                .update();
        mockMvc.perform(get("/api/account").cookie(session)).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/auth/me").cookie(session)).andExpect(jsonPath("$.user").value(nullValue()));
        // 다음 로그인 때 기한이 지난 것은 지워진다
        login("900000000000000008", "기한");
        assertThat(jdbc.sql("select count(*) from account_session where token_hash = :hash").param("hash", Sessions.hash(session.getValue()))
                .query(Integer.class).single()).isZero();
    }

    @Test
    void keepsALimitedNumberOfBrowsersLoggedIn() throws Exception {
        Cookie first = login("900000000000000009", "여러 기기");
        // 시각이 같으면 순서를 알 수 없어서 첫 로그인을 확실히 가장 오래된 것으로 만든다
        jdbc.sql("update account_session set created_at = :old where token_hash = :hash")
                .param("old", java.time.OffsetDateTime.now().minusDays(1)).param("hash", Sessions.hash(first.getValue()))
                .update();
        Cookie last = null;
        for (int i = 0; i < AccountStore.MAX_SESSIONS; i++) {
            last = login("900000000000000009", "여러 기기");
        }
        mockMvc.perform(get("/api/account").cookie(first)).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/account").cookie(last)).andExpect(status().isOk());
    }

    private static final String UID = "500777001";
    private static final String WUWA_LINK = "https://aki-gm-resources-oversea.aki-game.net/aki/gacha/index.html#/record"
            + "?svr_id=591d6af3&player_id=" + UID + "&lang=ko&svr_area=global&record_id=6f1a2b3c&resources_id=917dfa69";

    private static List<GachaRecord> wuwaHistory(String uid, int pulls) {
        List<GachaRecord> records = new ArrayList<>();
        long start = 1_790_000_000L;
        for (int i = 1; i <= pulls; i++) {
            boolean fiveStar = i % 40 == 0;
            long second = start + (i - 1) / 10 * 60;
            records.add(new GachaRecord(Long.toString(second * 10_000 + 100 + (i - 1) % 10), uid, "1", "",
                    fiveStar ? "1404" : "21010013", fiveStar ? "기염" : "흑야의 대검 · 현명", fiveStar ? "공명자" : "무기",
                    fiveStar ? 5 : 3, "2026-09-21 12:00:00"));
        }
        return records;
    }

    /** 명조 기록을 불러오는 작업을 끝까지 돌리고 작업 id를 받는다 */
    private String analyze(String uid, Cookie session) throws Exception {
        doAnswer(invocation -> KuroLink.parse(invocation.getArgument(0))).when(kuro).parseUrl(anyString());
        doAnswer(invocation -> new FetchResult(wuwaHistory(uid, 80), false, false)).when(kuro).fetchAll(eq(Game.WUTHERING_WAVES), any(), any());
        MvcResult started = mockMvc.perform(post("/api/games/wuwa/analyze").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"" + WUWA_LINK.replace(UID, uid) + "\",\"fullHistory\":false}"))
                .andExpect(status().isAccepted())
                .andReturn();
        String id = JsonPath.read(started.getResponse().getContentAsString(), "$.id");
        for (int i = 0; i < 100; i++) {
            var request = get("/api/jobs/" + id);
            String body = mockMvc.perform(session == null ? request : request.cookie(session)).andReturn().getResponse().getContentAsString();
            if (!"RUNNING".equals(JsonPath.read(body, "$.status"))) {
                return id;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("job did not finish");
    }

    @Test
    void savingWhileLoggedInPutsTheUidInTheAccount() throws Exception {
        Cookie session = login("900000000000000010", "저장");
        Cookie other = login("900000000000000011", "남");
        String job = analyze(UID, session);
        // 저장하기 전에는 내 것인지 말하지 않는다
        mockMvc.perform(get("/api/jobs/" + job).cookie(session)).andExpect(jsonPath("$.mine").value(nullValue()));
        mockMvc.perform(post("/api/jobs/" + job + "/save").cookie(session).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"listed\":true,\"memo\":\"본계\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.saved.storedRecords").value(80))
                .andExpect(jsonPath("$.mine").value(true));
        mockMvc.perform(get("/api/account").cookie(session))
                .andExpect(jsonPath("$.players", hasSize(1)))
                .andExpect(jsonPath("$.players[0].game").value("wuwa"))
                // 계정 주인에게는 UID를 가리지 않는다
                .andExpect(jsonPath("$.players[0].uid").value(UID))
                .andExpect(jsonPath("$.players[0].memo").value("본계"))
                .andExpect(jsonPath("$.players[0].records").value(80));
        // 로그인하지 않은 사람과 다른 계정에는 보이지 않는다
        mockMvc.perform(get("/api/jobs/" + job)).andExpect(jsonPath("$.mine").value(nullValue()));
        mockMvc.perform(get("/api/jobs/" + job).cookie(other)).andExpect(jsonPath("$.mine").value(false));
        mockMvc.perform(get("/api/account").cookie(other)).andExpect(jsonPath("$.players").isEmpty());
        // 계정에서 빼도 저장한 기록은 남는다
        mockMvc.perform(delete("/api/account/players/wuwa/" + UID).cookie(session)).andExpect(jsonPath("$.players").isEmpty());
        mockMvc.perform(get("/api/games/wuwa/players/" + UID)).andExpect(jsonPath("$.report.recordCount").value(80));
        mockMvc.perform(get("/api/jobs/" + job).cookie(session)).andExpect(jsonPath("$.mine").value(false));
        // 다시 넣고, 작업에서 뺄 수도 있다
        mockMvc.perform(post("/api/jobs/" + job + "/mine").cookie(session)).andExpect(jsonPath("$.mine").value(true));
        mockMvc.perform(post("/api/jobs/" + job + "/mine").cookie(session)).andExpect(jsonPath("$.mine").value(true));
        mockMvc.perform(get("/api/account").cookie(session)).andExpect(jsonPath("$.players", hasSize(1)));
        mockMvc.perform(delete("/api/jobs/" + job + "/mine").cookie(session)).andExpect(jsonPath("$.mine").value(false));
        mockMvc.perform(post("/api/jobs/" + job + "/mine").cookie(session)).andExpect(jsonPath("$.mine").value(true));
        // 저장한 기록을 지우면 계정에서도 빠진다
        mockMvc.perform(delete("/api/jobs/" + job + "/saved").cookie(session)).andExpect(status().isOk()).andExpect(jsonPath("$.mine").value(nullValue()));
        mockMvc.perform(get("/api/account").cookie(session)).andExpect(jsonPath("$.players").isEmpty());
    }

    @Test
    void savingWithoutALoginWorksAsBeforeAndCanBeClaimedLater() throws Exception {
        String uid = "500777002";
        String job = analyze(uid, null);
        mockMvc.perform(post("/api/jobs/" + job + "/save"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.saved.storedRecords").value(80))
                .andExpect(jsonPath("$.mine").value(nullValue()));
        // 로그인하지 않으면 계정에 넣을 수 없다
        mockMvc.perform(post("/api/jobs/" + job + "/mine")).andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/jobs/" + job + "/mine")).andExpect(status().isUnauthorized());
        // 나중에 로그인해서 넣는다
        Cookie session = login("900000000000000012", "나중에");
        mockMvc.perform(get("/api/jobs/" + job).cookie(session)).andExpect(jsonPath("$.mine").value(false));
        mockMvc.perform(post("/api/jobs/" + job + "/mine").cookie(session)).andExpect(jsonPath("$.mine").value(true));
        mockMvc.perform(get("/api/account").cookie(session)).andExpect(jsonPath("$.players[0].uid").value(uid));
        // 없는 작업, 저장하지 않은 작업은 넣을 수 없다
        mockMvc.perform(post("/api/jobs/no-such-job/mine").cookie(session)).andExpect(status().isNotFound());
        String unsaved = analyze("500777003", session);
        mockMvc.perform(post("/api/jobs/" + unsaved + "/mine").cookie(session))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("먼저 UID로 저장해 주세요."));
        // 남의 UID는 주소로 넣을 길이 없다: 빼는 주소만 있고, 없는 것을 빼도 아무 일 없다
        mockMvc.perform(delete("/api/account/players/wuwa/500777003").cookie(session)).andExpect(status().isOk());
        mockMvc.perform(delete("/api/account/players/wuwa/x%00y").cookie(session)).andExpect(status().isOk());
        mockMvc.perform(delete("/api/account/players/" + "g".repeat(300) + "/" + "9".repeat(300)).cookie(session)).andExpect(status().isOk());
        mockMvc.perform(delete("/api/jobs/" + job + "/saved")).andExpect(status().isOk());
    }

    @Test
    void deletingTheAccountRemovesEverythingButSavedRecords() throws Exception {
        String uid = "500777004";
        Cookie session = login("900000000000000013", "지우기");
        Cookie second = login("900000000000000013", "지우기");
        use(session, "wuwa", "GONE", true);
        String job = analyze(uid, session);
        mockMvc.perform(post("/api/jobs/" + job + "/save").cookie(session)).andExpect(jsonPath("$.mine").value(true));
        MvcResult deleted = mockMvc.perform(delete("/api/account").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user").value(nullValue()))
                .andReturn();
        assertThat(deleted.getResponse().getCookie(Sessions.COOKIE).getMaxAge()).isZero();
        // 모든 기기에서 로그인이 풀리고, 표시와 UID 목록이 지워진다
        mockMvc.perform(get("/api/account").cookie(session)).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/account").cookie(second)).andExpect(status().isUnauthorized());
        assertThat(jdbc.sql("select count(*) from account where discord_id = '900000000000000013'").query(Integer.class).single()).isZero();
        assertThat(jdbc.sql("select count(*) from account_player where uid = :uid").param("uid", uid).query(Integer.class).single()).isZero();
        // UID로 저장한 기록은 남는다 (기록 URL로 지운다)
        mockMvc.perform(get("/api/games/wuwa/players/" + uid)).andExpect(jsonPath("$.report.recordCount").value(80));
        // 다시 로그인하면 빈 계정이다
        Cookie again = login("900000000000000013", "지우기");
        mockMvc.perform(get("/api/account").cookie(again))
                .andExpect(jsonPath("$.codes").isEmpty())
                .andExpect(jsonPath("$.players").isEmpty());
        mockMvc.perform(delete("/api/jobs/" + job + "/saved")).andExpect(status().isOk());
    }

    private org.springframework.test.web.servlet.ResultActions saveSetting(Cookie session, String name, Long rev, String body) throws Exception {
        java.util.Map<String, Object> request = new java.util.LinkedHashMap<>();
        request.put("name", name);
        request.put("rev", rev);
        request.put("body", body);
        return mockMvc.perform(put("/api/account/settings").cookie(session).contentType(MediaType.APPLICATION_JSON)
                .content(tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(request)));
    }

    @Test
    void keepsScreenDataPerAccountAndRefusesAStaleSave() throws Exception {
        Cookie phone = login("900000000000000021", "자료");
        Cookie desktop = login("900000000000000021", "자료");
        Cookie other = login("900000000000000022", "남");
        MvcResult empty = mockMvc.perform(get("/api/account/settings").cookie(phone))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.settings").isEmpty())
                .andReturn();
        String owner = JsonPath.read(empty.getResponse().getContentAsString(), "$.owner");
        assertThat(owner).matches("[0-9a-f]{16}");
        // 처음 저장: 번호 1
        saveSetting(phone, "checklist.v1", 0L, "{\"visible\":[\"zzz\"],\"games\":{}}")
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.saved").value(true))
                .andExpect(jsonPath("$.rev").value(1))
                .andExpect(jsonPath("$.body").value(nullValue()));
        // 같은 계정의 다른 기기가 본다. 계정 표시는 같고, 다른 계정은 표시가 다르고 비어 있다
        mockMvc.perform(get("/api/account/settings").cookie(desktop))
                .andExpect(jsonPath("$.owner").value(owner))
                .andExpect(jsonPath("$.settings['checklist.v1'].rev").value(1))
                .andExpect(jsonPath("$.settings['checklist.v1'].body").value("{\"visible\":[\"zzz\"],\"games\":{}}"));
        MvcResult others = mockMvc.perform(get("/api/account/settings").cookie(other)).andExpect(jsonPath("$.settings").isEmpty()).andReturn();
        assertThat((String) JsonPath.read(others.getResponse().getContentAsString(), "$.owner")).isNotEqualTo(owner);
        // 다른 기기가 번호 1을 보고 고친다: 번호 2
        saveSetting(desktop, "checklist.v1", 1L, "{\"visible\":[],\"games\":{}}").andExpect(jsonPath("$.saved").value(true)).andExpect(jsonPath("$.rev").value(2));
        // 첫 기기는 아직 번호 1만 안다: 저장하지 않고 지금 값을 돌려준다
        saveSetting(phone, "checklist.v1", 1L, "{\"visible\":[\"wuwa\"],\"games\":{}}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.saved").value(false))
                .andExpect(jsonPath("$.rev").value(2))
                .andExpect(jsonPath("$.body").value("{\"visible\":[],\"games\":{}}"));
        // 처음이라고 알고(번호 0·비움) 저장해도 이미 있으면 저장하지 않는다
        saveSetting(phone, "checklist.v1", 0L, "{}").andExpect(jsonPath("$.saved").value(false)).andExpect(jsonPath("$.rev").value(2));
        saveSetting(phone, "checklist.v1", null, "{}").andExpect(jsonPath("$.saved").value(false));
        // 계정에 없는 이름은 화면이 알던 번호가 무엇이든 새로 넣는다
        saveSetting(phone, "income.zzz.v1", 7L, "{\"level\":2}").andExpect(jsonPath("$.saved").value(true)).andExpect(jsonPath("$.rev").value(1));
        // 한글과 그림 글자도 그대로 돌아온다
        String korean = "{\"games\":{\"zzz\":{\"sections\":{\"daily\":[{\"id\":\"c-1\",\"label\":\"커피 마시기 ☕😀\"}]}}}}";
        saveSetting(phone, "checklist.v1", 2L, korean).andExpect(jsonPath("$.saved").value(true)).andExpect(jsonPath("$.rev").value(3));
        mockMvc.perform(get("/api/account/settings").cookie(desktop)).andExpect(jsonPath("$.settings['checklist.v1'].body").value(korean));
        // 계정을 지우면 같이 지워진다
        mockMvc.perform(delete("/api/account").cookie(phone)).andExpect(status().isOk());
        assertThat(jdbc.sql("select count(*) from account_setting").query(Integer.class).single())
                .isEqualTo(jdbc.sql("select count(*) from account_setting s join account a on a.id = s.account_id").query(Integer.class).single());
        Cookie again = login("900000000000000021", "자료");
        mockMvc.perform(get("/api/account/settings").cookie(again)).andExpect(jsonPath("$.settings").isEmpty());
    }

    @Test
    void refusesScreenDataItCannotKeepWithoutBreaking() throws Exception {
        Cookie session = login("900000000000000023", "이상한 값");
        String ok = "{\"a\":1}";
        // 이름: 모양이 틀린 것, 너무 긴 것, 없는 것
        for (String name : new String[] {"", "Checklist.v1", "checklist..v1", ".checklist", "checklist.v1.", "a/b", "../x", "한글", "a".repeat(21), "a.b.c.d.e.f", "a b", "a\u0000b"}) {
            saveSetting(session, name, 0L, ok).andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value("저장할 수 없는 값이에요."));
        }
        saveSetting(session, null, 0L, ok).andExpect(status().isBadRequest());
        // 값: JSON 객체가 아닌 것, 깨진 것, 널 문자, 짝 잃은 글자, 너무 긴 것, 아주 깊은 것, 없는 것
        for (String body : new String[] {"", "[]", "1", "\"x\"", "null", "{", "{\"a\":}", "{\"a\":\"\u0000\"}",
                "{\"a\":\"" + "x".repeat(60_000) + "\"}", "{\"a\":" + "[".repeat(5000) + "]".repeat(5000) + "}"}) {
            saveSetting(session, "checklist.v1", 0L, body).andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value("저장할 수 없는 값이에요."));
        }
        saveSetting(session, "checklist.v1", 0L, null).andExpect(status().isBadRequest());
        // 짝 잃은 글자 (요청 JSON의 \\ud83d 같은 이스케이프로 들어온다): DB가 받지 못하는 글자라 거절한다
        for (String escaped : new String[] {"\\ud83d", "\\ude00x", "x\\ud83d\\ud83d"}) {
            mockMvc.perform(put("/api/account/settings").cookie(session).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"checklist.v1\",\"rev\":0,\"body\":\"{\\\"a\\\":\\\"" + escaped + "\\\"}\"}"))
                    .andExpect(status().isBadRequest());
        }
        saveSetting(session, "checklist.v1", -1L, ok).andExpect(status().isBadRequest());
        // 모양이 틀린 요청
        mockMvc.perform(put("/api/account/settings").cookie(session).contentType(MediaType.APPLICATION_JSON).content("{\"name\":[],\"body\":{}}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(put("/api/account/settings").cookie(session).contentType(MediaType.APPLICATION_JSON).content("not json"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/account/settings").cookie(session).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isMethodNotAllowed());
        mockMvc.perform(get("/api/account/settings").cookie(session)).andExpect(jsonPath("$.settings").isEmpty());
        // 가장 긴 값은 들어간다
        String longest = "{\"a\":\"" + "가".repeat(60_000 - 8) + "\"}";
        saveSetting(session, "checklist.v1", 0L, longest).andExpect(jsonPath("$.saved").value(true));
        // 이름은 서른 개까지
        for (int i = 0; i < 29; i++) {
            saveSetting(session, "n" + i, 0L, ok).andExpect(jsonPath("$.saved").value(true));
        }
        saveSetting(session, "onemore", 0L, ok).andExpect(status().isBadRequest());
        // 있던 이름은 그대로 고칠 수 있다
        saveSetting(session, "n0", 1L, "{\"a\":2}").andExpect(jsonPath("$.saved").value(true)).andExpect(jsonPath("$.rev").value(2));
    }

    @Test
    void needsALoginForScreenData() throws Exception {
        mockMvc.perform(get("/api/account/settings")).andExpect(status().isUnauthorized());
        mockMvc.perform(put("/api/account/settings").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"checklist.v1\",\"rev\":0,\"body\":\"{}\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(put("/api/account/settings").cookie(new Cookie(Sessions.COOKIE, "x".repeat(43))).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"checklist.v1\",\"rev\":0,\"body\":\"{}\"}"))
                .andExpect(status().isUnauthorized());
    }
}
