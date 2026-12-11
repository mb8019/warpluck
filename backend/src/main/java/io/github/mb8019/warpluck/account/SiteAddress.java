package io.github.mb8019.warpluck.account;

import java.util.Locale;
import java.util.regex.Pattern;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.stereotype.Component;

/**
 * 방문자가 보는 사이트 주소 (디스코드에 등록한 돌아올 주소와 쿠키의 Secure 표시에 쓴다).
 * 설정(WARPLUCK_SITE_URL)이 있으면 그 값, 없으면 요청의 호스트로 만든다: 도메인이면 https(공개 사이트는 HTTPS 프록시 뒤에 있고
 * 그 뒤로는 http라서 요청만 봐서는 알 수 없다), 그 밖(localhost, IP)에는 http.
 * 호스트를 속여도 디스코드가 등록된 주소로만 돌려보내므로 다른 곳으로 끌려가지 않는다
 */
@Component
public class SiteAddress {

    /** 도메인 모양의 호스트 (frontend/nginx.conf의 사이트 주소 규칙과 같다) */
    private static final Pattern DOMAIN = Pattern.compile("[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)*\\.[a-z]{2,}");
    private static final Pattern HOST = Pattern.compile("[a-z0-9.\\-]{1,253}");

    private final AccountProperties properties;

    public SiteAddress(AccountProperties properties) {
        this.properties = properties;
    }

    /** "https://warpluck.example.com" (끝에 /가 없다) */
    public String of(HttpServletRequest request) {
        if (!properties.siteUrl().isEmpty()) {
            return properties.siteUrl();
        }
        String host = request.getServerName() == null ? "" : request.getServerName().toLowerCase(Locale.ROOT);
        if (DOMAIN.matcher(host).matches()) {
            return "https://" + host;
        }
        if (!HOST.matcher(host).matches()) {
            host = "localhost";
        }
        int port = request.getServerPort();
        return "http://" + host + (port == 80 || port <= 0 ? "" : ":" + port);
    }

    /** 쿠키를 https로만 보내게 할지 */
    public boolean secure(HttpServletRequest request) {
        return of(request).startsWith("https://");
    }
}
