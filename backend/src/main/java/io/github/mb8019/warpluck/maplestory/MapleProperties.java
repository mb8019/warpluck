package io.github.mb8019.warpluck.maplestory;

import java.time.Duration;
import java.util.regex.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 메이플스토리 소식 화면. 넥슨 Open API의 공지 목록(공지사항, 업데이트, 진행 중 이벤트)을 받아 둔다.
 * API 키(비밀값)가 있어야 받는다: 없으면 받으러 가지 않고 화면에는 "준비 중"으로 보여 준다.
 * 키는 헤더(x-nxopen-api-key)로만 보내고 로그나 응답에 넣지 않는다.
 *
 * @param enabled    끄면 "지금은 볼 수 없어요"로 답하고 받으러 가지 않는다
 * @param apiUrl     넥슨 Open API 주소
 * @param apiKey     넥슨 Open API 키 (WARPLUCK_NEXON_API_KEY). 개발 단계 키는 하루 1,000번까지라 dailyCalls로 막아 둔다
 * @param dailyCalls 하루(한국 날짜)에 보내는 요청의 한도. 넘으면 다음 날까지 받지 않는다
 * @param refresh    이만큼 지나면 다시 받는다
 * @param checkEvery 받을 때가 됐는지 보는 간격 (받지 못했으면 이 간격으로 다시 해 본다)
 * @param timeout    요청 제한 시간
 */
@ConfigurationProperties("warpluck.maplestory")
public record MapleProperties(
        boolean enabled,
        String apiUrl,
        String apiKey,
        int dailyCalls,
        Duration refresh,
        Duration checkEvery,
        Duration timeout) {

    private static final Pattern KEY = Pattern.compile("[A-Za-z0-9_\\-]{10,300}");
    /** https, 또는 이 기계·안쪽 망의 http만 (키를 암호화 없이 바깥으로 보내지 않게. 안쪽 http는 테스트용 흉내 서버) */
    private static final Pattern URL = Pattern.compile(
            "https://[A-Za-z0-9.\\-]+(?::\\d{1,5})?|http://(?:localhost|127\\.\\d+\\.\\d+\\.\\d+|10\\.\\d+\\.\\d+\\.\\d+|172\\.(?:1[6-9]|2\\d|3[01])\\.\\d+\\.\\d+|192\\.168\\.\\d+\\.\\d+)(?::\\d{1,5})?");

    public MapleProperties {
        apiUrl = apiUrl == null ? "" : apiUrl.strip().replaceAll("/+$", "");
        apiKey = apiKey == null ? "" : apiKey.strip();
        dailyCalls = Math.max(0, Math.min(dailyCalls, 100_000));
        refresh = refresh == null ? Duration.ofMinutes(30) : refresh;
        checkEvery = checkEvery == null ? Duration.ofMinutes(5) : checkEvery;
        timeout = timeout == null ? Duration.ofSeconds(10) : timeout;
    }

    /** 받을 수 있는지 (켜져 있고, 주소와 키가 제 모양인지) */
    public boolean ready() {
        return enabled && URL.matcher(apiUrl).matches() && KEY.matcher(apiKey).matches();
    }

    /** 방문자의 키로 받는 일(스타포스 기록)을 할 수 있는지: 서버의 키는 없어도 된다 */
    public boolean usable() {
        return enabled && URL.matcher(apiUrl).matches();
    }

    /** 키가 로그에 찍히지 않게 한다 (레코드의 기본 toString은 모든 값을 적는다) */
    @Override
    public String toString() {
        return "MapleProperties[enabled=" + enabled + ", apiUrl=" + apiUrl + ", apiKey=" + (apiKey.isEmpty() ? "(없음)" : "(가림)") + "]";
    }
}
