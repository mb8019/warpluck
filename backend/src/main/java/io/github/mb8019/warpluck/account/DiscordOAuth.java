package io.github.mb8019.warpluck.account;

import java.util.Optional;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

import tools.jackson.databind.JsonNode;

/**
 * 디스코드로 로그인 (OAuth2 인가 코드 방식). 청하는 권한은 identify 하나다: 계정 번호·이름·아이디·프로필 사진만 받고 이메일·서버 목록은 받지 않는다.
 * 디스코드가 준 토큰은 이름을 묻는 데 한 번 쓰고 버린다 (어디에도 남기지 않는다). 비밀값·토큰·코드는 로그에 적지 않는다
 */
@Component
public class DiscordOAuth {

    private static final Logger log = LoggerFactory.getLogger(DiscordOAuth.class);
    private static final Pattern ID = Pattern.compile("\\d{5,24}");
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9._~+/=\\-]{10,400}");
    /** 이름에 넣지 않는 글자: 제어 문자·보이지 않는 글자·줄 방향을 바꾸는 글자 */
    private static final Pattern UNSEEN = Pattern.compile("[\\p{C}\\p{Z}&&[^ ]]");
    static final int MAX_NAME = 32;
    private static final Pattern AVATAR = Pattern.compile("(?:a_)?[0-9a-f]{32}");

    /**
     * @param id       디스코드 계정 번호
     * @param name     보이는 이름 (없으면 사용자 이름)
     * @param username 디스코드 아이디 (사람마다 하나뿐이라 이름을 똑같이 바꾼 사람과 구별된다). 모르면 null
     * @param avatar   프로필 사진의 이름. 사진이 없으면 null
     */
    public record DiscordUser(String id, String name, String username, String avatar) {
    }

    private final RestClient restClient;
    private final AccountProperties properties;

    public DiscordOAuth(RestClient accountRestClient, AccountProperties properties) {
        this.restClient = accountRestClient;
        this.properties = properties;
    }

    /** 디스코드의 동의 화면 주소. 전에 동의한 사람은 화면 없이 바로 돌아온다(prompt=none) */
    public String authorizeUrl(String redirectUri, String state) {
        return UriComponentsBuilder.fromUriString(properties.authorizeUrl())
                .queryParam("response_type", "code")
                .queryParam("client_id", properties.discordClientId())
                .queryParam("scope", "identify")
                .queryParam("redirect_uri", "{redirect}")
                .queryParam("state", "{state}")
                .queryParam("prompt", "none")
                .encode()
                .buildAndExpand(redirectUri, state)
                .toUriString();
    }

    /** 돌아올 때 받은 코드로 누구인지 묻는다. 디스코드가 거절하거나 답이 이상하면 비어 있다 */
    public Optional<DiscordUser> user(String code, String redirectUri) {
        try {
            MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
            form.add("grant_type", "authorization_code");
            form.add("code", code);
            form.add("redirect_uri", redirectUri);
            form.add("client_id", properties.discordClientId());
            form.add("client_secret", properties.discordClientSecret());
            JsonNode token = restClient.post().uri(properties.apiUrl() + "/oauth2/token")
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(form)
                    .retrieve()
                    .body(JsonNode.class);
            String access = token == null ? "" : token.path("access_token").asString("");
            if (!TOKEN.matcher(access).matches()) {
                log.warn("discord login: token answer without a usable token");
                return Optional.empty();
            }
            JsonNode user = restClient.get().uri(properties.apiUrl() + "/users/@me")
                    .header("Authorization", "Bearer " + access)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(JsonNode.class);
            String id = user == null ? "" : user.path("id").asString("");
            if (!ID.matcher(id).matches()) {
                log.warn("discord login: user answer without an id");
                return Optional.empty();
            }
            String username = clean(user.path("username").asString(""));
            String avatar = user.path("avatar").asString("");
            return Optional.of(new DiscordUser(id, name(user.path("global_name").asString(""), username),
                    username.isEmpty() ? null : username, AVATAR.matcher(avatar).matches() ? avatar : null));
        } catch (RestClientResponseException e) {
            // 본문에는 토큰이나 코드가 섞여 있을 수 있어 상태 코드만 남긴다
            log.warn("discord login: discord answered {}", e.getStatusCode().value());
            return Optional.empty();
        } catch (RuntimeException e) {
            log.warn("discord login: request failed ({})", e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    /** 화면에 보여 줄 이름: 보이는 이름, 없으면 사용자 이름, 그것도 없으면 "디스코드 사용자" */
    static String name(String globalName, String username) {
        for (String candidate : new String[] {globalName, username}) {
            String clean = clean(candidate);
            if (!clean.isEmpty()) {
                return clean;
            }
        }
        return "디스코드 사용자";
    }

    private static String clean(String text) {
        String clean = UNSEEN.matcher(text == null ? "" : text).replaceAll("").strip().replaceAll(" {2,}", " ");
        int end = clean.offsetByCodePoints(0, Math.min(MAX_NAME, clean.codePointCount(0, clean.length())));
        return clean.substring(0, end).strip();
    }
}
