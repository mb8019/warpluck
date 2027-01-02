package io.github.mb8019.warpluck.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Duration;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import io.github.mb8019.warpluck.account.DiscordOAuth.DiscordUser;

@ExtendWith(OutputCaptureExtension.class)
class DiscordOAuthTest {

    private static final String SECRET = "AbCdEfGhIjKlMnOpQrStUvWxYz012345";
    private static final String TOKEN = "access-Token_0123456789.abc";
    private static final String REDIRECT = "https://warpluck.example.com/api/auth/discord/callback";

    private MockRestServiceServer server;
    private DiscordOAuth discord;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        discord = new DiscordOAuth(builder.build(), new AccountProperties("123456789012345678", SECRET, "",
                "https://discord.com/oauth2/authorize", "https://discord.com/api", 90, Duration.ofSeconds(8), 20));
    }

    private void tokenAnswer(String json) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "authorization_code");
        form.add("code", "the-code");
        form.add("redirect_uri", REDIRECT);
        form.add("client_id", "123456789012345678");
        form.add("client_secret", SECRET);
        server.expect(requestTo("https://discord.com/api/oauth2/token"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().formData(form))
                .andRespond(withSuccess(json, MediaType.APPLICATION_JSON));
    }

    private void userAnswer(String json) {
        server.expect(requestTo("https://discord.com/api/users/@me"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer " + TOKEN))
                .andRespond(withSuccess(json, MediaType.APPLICATION_JSON));
    }

    @Test
    void buildsTheConsentAddress() {
        String url = discord.authorizeUrl(REDIRECT, "abcDEF_-123.wuwa/codes");
        assertThat(url).isEqualTo("https://discord.com/oauth2/authorize?response_type=code&client_id=123456789012345678&scope=identify"
                + "&redirect_uri=https%3A%2F%2Fwarpluck.example.com%2Fapi%2Fauth%2Fdiscord%2Fcallback&state=abcDEF_-123.wuwa%2Fcodes&prompt=none");
        assertThat(url).doesNotContain(SECRET);
    }

    @Test
    void asksDiscordWhoItIs(CapturedOutput output) {
        tokenAnswer("{\"token_type\":\"Bearer\",\"access_token\":\"" + TOKEN + "\",\"expires_in\":604800,\"refresh_token\":\"r\",\"scope\":\"identify\"}");
        userAnswer("{\"id\":\"80351110224678912\",\"username\":\"nelly\",\"global_name\":\"넬리 ✨\",\"avatar\":\"8342729096ea3675442027381ff50dfe\",\"email\":\"x@example.com\"}");
        assertThat(discord.user("the-code", REDIRECT)).contains(new DiscordUser("80351110224678912", "넬리 ✨", "nelly", "8342729096ea3675442027381ff50dfe"));
        server.verify();
        assertThat(output.getAll()).doesNotContain(SECRET).doesNotContain(TOKEN).doesNotContain("the-code");
    }

    @Test
    void usesTheUsernameWhenThereIsNoDisplayName() {
        tokenAnswer("{\"access_token\":\"" + TOKEN + "\"}");
        userAnswer("{\"id\":\"80351110224678912\",\"username\":\"nelly\",\"global_name\":null}");
        assertThat(discord.user("the-code", REDIRECT)).contains(new DiscordUser("80351110224678912", "nelly", "nelly", null));
    }

    @Test
    void givesNothingWhenDiscordRefusesOrAnswersOddly(CapturedOutput output) {
        // 코드가 틀렸거나 이미 쓴 코드
        server.expect(requestTo("https://discord.com/api/oauth2/token"))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"error\":\"invalid_grant\",\"error_description\":\"Invalid \\\"code\\\" in request: the-code\"}"));
        assertThat(discord.user("the-code", REDIRECT)).isEmpty();
        // 본문은 남기지 않고 상태만 남긴다
        assertThat(output.getAll()).contains("discord answered 400").doesNotContain("invalid_grant").doesNotContain("the-code");
        server.reset();
        for (String token : new String[] {"{}", "{\"access_token\":null}", "{\"access_token\":\"a b\\nInjected: 1\"}", "{\"access_token\":{\"x\":1}}", "[]", "null", "not json"}) {
            tokenAnswer(token);
            assertThat(discord.user("the-code", REDIRECT)).as(token).isEmpty();
            server.reset();
        }
        for (String user : new String[] {"{}", "{\"id\":null,\"username\":\"x\"}", "{\"id\":\"not-a-number\"}", "{\"id\":\"" + "9".repeat(25) + "\"}", "[]", "<html>"}) {
            tokenAnswer("{\"access_token\":\"" + TOKEN + "\"}");
            userAnswer(user);
            assertThat(discord.user("the-code", REDIRECT)).as(user).isEmpty();
            server.reset();
        }
        tokenAnswer("{\"access_token\":\"" + TOKEN + "\"}");
        server.expect(requestTo("https://discord.com/api/users/@me")).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        assertThat(discord.user("the-code", REDIRECT)).isEmpty();
        server.reset();
        server.expect(requestTo("https://discord.com/api/oauth2/token")).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        assertThat(discord.user("the-code", REDIRECT)).isEmpty();
        assertThat(output.getAll()).doesNotContain(SECRET).doesNotContain(TOKEN);
    }

    @Test
    void numbersAsIdsAreReadToo() {
        // 디스코드는 번호를 글로 주지만, 숫자로 와도 읽는다
        tokenAnswer("{\"access_token\":\"" + TOKEN + "\"}");
        userAnswer("{\"id\":80351110224678912,\"username\":\"nelly\"}");
        Optional<DiscordUser> user = discord.user("the-code", REDIRECT);
        assertThat(user).contains(new DiscordUser("80351110224678912", "nelly", "nelly", null));
    }

    @Test
    void takesOnlyAvatarNamesOfTheRightShape() {
        for (String avatar : new String[] {"null", "\"../../x\"", "\"8342729096ea3675442027381ff50dfe/..\"", "5", "{}"}) {
            tokenAnswer("{\"access_token\":\"" + TOKEN + "\"}");
            userAnswer("{\"id\":\"80351110224678912\",\"username\":\"nelly\",\"avatar\":" + avatar + "}");
            assertThat(discord.user("the-code", REDIRECT)).as(avatar).contains(new DiscordUser("80351110224678912", "nelly", "nelly", null));
            server.reset();
        }
        tokenAnswer("{\"access_token\":\"" + TOKEN + "\"}");
        userAnswer("{\"id\":\"80351110224678912\",\"avatar\":\"a_8342729096ea3675442027381ff50dfe\"}");
        assertThat(discord.user("the-code", REDIRECT)).contains(new DiscordUser("80351110224678912", "디스코드 사용자", null, "a_8342729096ea3675442027381ff50dfe"));
    }

    @Test
    void cleansNames() {
        assertThat(DiscordOAuth.name("민수", "minsu")).isEqualTo("민수");
        assertThat(DiscordOAuth.name("", "minsu")).isEqualTo("minsu");
        assertThat(DiscordOAuth.name(null, null)).isEqualTo("디스코드 사용자");
        assertThat(DiscordOAuth.name("  ​‮ ", "\u0000")).isEqualTo("디스코드 사용자");
        // 제어 문자·보이지 않는 글자·줄 방향을 바꾸는 글자·줄바꿈은 빼고, 빈칸은 하나로
        assertThat(DiscordOAuth.name("a\u0000b‮c\nd​e   f g", "x")).isEqualTo("abcde fg");
        // 길면 글자 단위로 자른다 (이모지를 반으로 자르지 않는다)
        String long1 = "가".repeat(50);
        assertThat(DiscordOAuth.name(long1, "x")).isEqualTo("가".repeat(32));
        String emoji = "😀".repeat(40);
        String cut = DiscordOAuth.name(emoji, "x");
        assertThat(cut).isEqualTo("😀".repeat(32));
        assertThat(cut.length()).isLessThanOrEqualTo(64);
        assertThat(DiscordOAuth.name("<script>alert(1)</script>", "x")).isEqualTo("<script>alert(1)</script>");
    }
}
