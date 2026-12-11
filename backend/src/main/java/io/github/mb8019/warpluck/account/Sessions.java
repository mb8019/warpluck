package io.github.mb8019.warpluck.account;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.regex.Pattern;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import io.github.mb8019.warpluck.config.UserFacingException;

/**
 * 로그인한 브라우저를 알아보는 쿠키. 값은 무작위 256비트이고 스크립트가 읽지 못한다(HttpOnly).
 * 다른 사이트가 시킨 요청(양식 제출 등)에는 붙지 않는다(SameSite=Lax): 남이 내 계정의 표시를 바꾸게 만들 수 없다.
 * 서버에는 값의 해시만 둔다
 */
@Component
public class Sessions {

    public static final String COOKIE = "warpluck_session";
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_-]{43}");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final AccountStore store;
    private final AccountProperties properties;
    private final Clock clock;

    @Autowired
    public Sessions(AccountStore store, AccountProperties properties) {
        this(store, properties, Clock.systemUTC());
    }

    Sessions(AccountStore store, AccountProperties properties, Clock clock) {
        this.store = store;
        this.properties = properties;
        this.clock = clock;
    }

    /** 무작위 256비트 값 (쿠키 값, 로그인 확인 값) */
    static String randomToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Optional<String> token(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return Optional.empty();
        }
        for (Cookie cookie : cookies) {
            if (COOKIE.equals(cookie.getName()) && cookie.getValue() != null && TOKEN.matcher(cookie.getValue()).matches()) {
                return Optional.of(cookie.getValue());
            }
        }
        return Optional.empty();
    }

    /** 이 요청을 보낸 브라우저가 로그인해 있으면 그 계정. 로그인 기능이 꺼져 있으면 쿠키가 있어도 로그인하지 않은 것으로 본다 */
    public Optional<Account> current(HttpServletRequest request) {
        if (!properties.enabled()) {
            return Optional.empty();
        }
        return token(request).flatMap(token -> store.bySession(hash(token), Instant.now(clock)));
    }

    /** 로그인해야 하는 요청에서 쓴다 */
    public Account require(HttpServletRequest request) {
        return current(request).orElseThrow(() -> new UserFacingException(HttpStatus.UNAUTHORIZED, "로그인이 풀렸어요. 다시 로그인해 주세요."));
    }

    /** 이 브라우저를 로그인시킨다. 돌려준 쿠키를 응답에 붙인다 */
    public ResponseCookie start(Account account, boolean secure) {
        String token = randomToken();
        Instant now = Instant.now(clock);
        Duration life = Duration.ofDays(properties.sessionDays());
        store.addSession(account.id(), hash(token), now, now.plus(life));
        return cookie(token, life, secure);
    }

    /** 이 브라우저를 로그아웃시킨다 (다른 브라우저의 로그인은 그대로 둔다). 돌려준 쿠키를 응답에 붙이면 쿠키가 지워진다 */
    public ResponseCookie end(HttpServletRequest request, boolean secure) {
        token(request).ifPresent(token -> store.deleteSession(hash(token)));
        return cookie("", Duration.ZERO, secure);
    }

    /** 요청이 로그인 쿠키를 가져왔는지 (값이 맞는지는 보지 않는다) */
    public boolean presented(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        return cookies != null && Arrays.stream(cookies).anyMatch(cookie -> COOKIE.equals(cookie.getName()));
    }

    private static ResponseCookie cookie(String value, Duration life, boolean secure) {
        return ResponseCookie.from(COOKIE, value).httpOnly(true).secure(secure).sameSite("Lax").path("/").maxAge(life).build();
    }
}
