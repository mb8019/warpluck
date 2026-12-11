package io.github.mb8019.warpluck.account;

import java.time.Duration;
import java.util.regex.Pattern;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 디스코드로 로그인. 디스코드 개발자 포털에서 만든 앱의 클라이언트 ID와 비밀값이 있어야 켜진다: 없으면 로그인 단추가 보이지 않고
 * 사이트는 그대로 돈다. 비밀값은 디스코드에 토큰을 청할 때만 보내고 로그나 응답에 넣지 않는다.
 *
 * @param discordClientId     앱의 클라이언트 ID (WARPLUCK_DISCORD_CLIENT_ID)
 * @param discordClientSecret 앱의 클라이언트 비밀값 (WARPLUCK_DISCORD_CLIENT_SECRET)
 * @param siteUrl             사이트 주소 (WARPLUCK_SITE_URL, 예: https://warpluck.example.com). 디스코드에 등록한 돌아올 주소를 만들 때 쓴다.
 *                            비우면 요청의 호스트로 만든다 (도메인이면 https)
 * @param authorizeUrl        디스코드의 동의 화면 주소 (테스트에서 흉내 서버로 바꾼다)
 * @param apiUrl              디스코드 API 주소
 * @param sessionDays         로그인이 유지되는 날 수
 * @param timeout             디스코드 요청 제한 시간
 * @param loginsPerMinute     IP마다 1분에 로그인을 시작·마무리할 수 있는 횟수
 */
@ConfigurationProperties("warpluck.account")
public record AccountProperties(
        String discordClientId,
        String discordClientSecret,
        String siteUrl,
        String authorizeUrl,
        String apiUrl,
        int sessionDays,
        Duration timeout,
        int loginsPerMinute) {

    private static final Pattern CLIENT_ID = Pattern.compile("\\d{15,25}");
    private static final Pattern SECRET = Pattern.compile("[A-Za-z0-9_\\-.]{16,200}");
    /** https, 또는 이 기계·안쪽 망의 http만 (비밀값을 암호화 없이 바깥으로 보내지 않게. 안쪽 http는 테스트용 흉내 서버) */
    private static final Pattern URL = Pattern.compile(
            "https://[A-Za-z0-9.\\-]+(?::\\d{1,5})?(?:/[A-Za-z0-9._~/\\-]*)?"
                    + "|http://(?:localhost|127\\.\\d+\\.\\d+\\.\\d+|10\\.\\d+\\.\\d+\\.\\d+|172\\.(?:1[6-9]|2\\d|3[01])\\.\\d+\\.\\d+|192\\.168\\.\\d+\\.\\d+)"
                    + "(?::\\d{1,5})?(?:/[A-Za-z0-9._~/\\-]*)?");
    private static final Pattern SITE = Pattern.compile("https?://[A-Za-z0-9.\\-]+(?::\\d{1,5})?");

    public AccountProperties {
        discordClientId = discordClientId == null ? "" : discordClientId.strip();
        discordClientSecret = discordClientSecret == null ? "" : discordClientSecret.strip();
        siteUrl = siteUrl == null ? "" : siteUrl.strip().replaceAll("/+$", "");
        // 사이트 주소가 이상하면(경로가 붙었거나 다른 글) 없는 것으로 보고 요청의 호스트로 만든다
        siteUrl = SITE.matcher(siteUrl).matches() ? siteUrl : "";
        authorizeUrl = authorizeUrl == null ? "" : authorizeUrl.strip();
        apiUrl = apiUrl == null ? "" : apiUrl.strip().replaceAll("/+$", "");
        sessionDays = Math.max(1, Math.min(sessionDays == 0 ? 90 : sessionDays, 400));
        timeout = timeout == null ? Duration.ofSeconds(8) : timeout;
        loginsPerMinute = loginsPerMinute <= 0 ? 20 : loginsPerMinute;
    }

    /** 로그인을 쓸 수 있는지 (ID와 비밀값, 주소가 제 모양인지) */
    public boolean enabled() {
        return CLIENT_ID.matcher(discordClientId).matches() && SECRET.matcher(discordClientSecret).matches()
                && URL.matcher(authorizeUrl).matches() && URL.matcher(apiUrl).matches();
    }

    /** ID나 비밀값을 넣기는 했는데 모양이 틀려서 꺼져 있는지 (설정한 사람이 로그로 알 수 있게) */
    public boolean misconfigured() {
        return !enabled() && (!discordClientId.isEmpty() || !discordClientSecret.isEmpty());
    }

    /** 비밀값이 로그에 찍히지 않게 한다 (레코드의 기본 toString은 모든 값을 적는다) */
    @Override
    public String toString() {
        return "AccountProperties[discordClientId=" + (discordClientId.isEmpty() ? "(없음)" : "(있음)") + ", discordClientSecret="
                + (discordClientSecret.isEmpty() ? "(없음)" : "(가림)") + ", siteUrl=" + siteUrl + "]";
    }
}
