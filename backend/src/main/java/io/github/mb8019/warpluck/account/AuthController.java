package io.github.mb8019.warpluck.account;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.regex.Pattern;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.github.mb8019.warpluck.account.DiscordOAuth.DiscordUser;
import io.github.mb8019.warpluck.config.FixedWindowRateLimiter;

/**
 * 디스코드로 로그인·로그아웃.
 * <ol>
 * <li>/discord/login: 무작위 확인 값을 쿠키에 두고 디스코드의 동의 화면으로 보낸다
 * <li>/discord/callback: 디스코드가 돌려보낸 확인 값이 쿠키와 같을 때만(남이 만든 로그인 링크를 막는다) 코드로 누구인지 묻고,
 * 로그인 쿠키를 붙여 보던 화면으로 돌려보낸다
 * </ol>
 * 잘못되면 오류 화면 대신 사이트로 돌려보내고 주소의 ?login= 값으로 까닭을 알린다 (화면이 안내를 보여 준다)
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private static final Logger log = LoggerFactory.getLogger(AuthController.class);
    /** 로그인하는 동안만 두는 쿠키: "확인 값.돌아갈 화면" */
    static final String LOGIN_COOKIE = "warpluck_login";
    private static final Duration LOGIN_TIME = Duration.ofMinutes(10);
    /** 돌아갈 화면 (주소의 # 뒤: wuwa/codes) */
    private static final Pattern PAGE = Pattern.compile("[a-z0-9/_-]{0,40}");
    private static final Pattern LOGIN_VALUE = Pattern.compile("[A-Za-z0-9_-]{43}\\.[a-z0-9/_-]{0,40}");
    private static final Pattern CODE = Pattern.compile("[A-Za-z0-9._~\\-]{1,200}");

    /**
     * @param enabled 로그인 기능이 켜져 있는지 (꺼져 있으면 화면이 로그인 단추를 보이지 않는다)
     * @param user    로그인해 있으면 그 사람
     */
    public record Me(boolean enabled, User user) {
    }

    public record User(String name) {
    }

    private final AccountProperties properties;
    private final DiscordOAuth discord;
    private final AccountStore store;
    private final Sessions sessions;
    private final SiteAddress address;
    private final FixedWindowRateLimiter limiter;

    public AuthController(AccountProperties properties, DiscordOAuth discord, AccountStore store, Sessions sessions, SiteAddress address) {
        this.properties = properties;
        this.discord = discord;
        this.store = store;
        this.sessions = sessions;
        this.address = address;
        this.limiter = new FixedWindowRateLimiter(properties.loginsPerMinute());
    }

    /** 켜져 있는지 시작할 때 한 번 알린다 (설정을 넣은 사람이 확인할 수 있게. ID와 비밀값은 남기지 않는다) */
    @EventListener(ApplicationReadyEvent.class)
    void announce() {
        if (properties.enabled()) {
            log.info("discord login on (site address: {})", properties.siteUrl().isEmpty() ? "from the request host" : properties.siteUrl());
        } else if (properties.misconfigured()) {
            log.warn("discord login off: WARPLUCK_DISCORD_CLIENT_ID or WARPLUCK_DISCORD_CLIENT_SECRET is missing or not shaped like one");
        } else {
            log.info("discord login off: WARPLUCK_DISCORD_CLIENT_ID and WARPLUCK_DISCORD_CLIENT_SECRET are not set");
        }
    }

    @GetMapping("/me")
    public ResponseEntity<Me> me(HttpServletRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(me(sessions.current(request)));
    }

    private Me me(Optional<Account> account) {
        return new Me(properties.enabled(), account.map(found -> new User(found.name())).orElse(null));
    }

    @GetMapping("/discord/login")
    public ResponseEntity<Void> login(@RequestParam(name = "page", required = false) String page, HttpServletRequest request) {
        String site = address.of(request);
        String back = page != null && PAGE.matcher(page).matches() ? page : "";
        if (!properties.enabled()) {
            return back(site, "off", back, null);
        }
        if (!limiter.tryAcquire(request.getRemoteAddr())) {
            return back(site, "busy", back, null);
        }
        String state = Sessions.randomToken() + "." + back;
        ResponseCookie cookie = loginCookie(state, LOGIN_TIME, site);
        return ResponseEntity.status(HttpStatus.FOUND)
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, cookie.toString())
                .location(URI.create(discord.authorizeUrl(redirectUri(site), state)))
                .build();
    }

    @GetMapping("/discord/callback")
    public ResponseEntity<Void> callback(
            @RequestParam(name = "code", required = false) String code,
            @RequestParam(name = "state", required = false) String state,
            @RequestParam(name = "error", required = false) String error,
            HttpServletRequest request) {
        String site = address.of(request);
        // 확인 값 쿠키는 한 번 쓰고 지운다
        ResponseCookie clear = loginCookie("", Duration.ZERO, site);
        String expected = loginValue(request);
        String back = expected == null ? "" : expected.substring(expected.indexOf('.') + 1);
        if (!properties.enabled()) {
            return back(site, "off", back, clear);
        }
        if (expected == null || state == null || !same(expected, state)) {
            // 쿠키가 없거나(10분이 지났거나 다른 브라우저) 확인 값이 다르다: 이 브라우저가 시작한 로그인이 아니다
            return back(site, "expired", back, clear);
        }
        if (error != null || code == null) {
            // 동의 화면에서 취소했다
            return back(site, "cancelled", back, clear);
        }
        if (!CODE.matcher(code).matches() || !limiter.tryAcquire(request.getRemoteAddr())) {
            return back(site, "failed", back, clear);
        }
        Optional<DiscordUser> user = discord.user(code, redirectUri(site));
        if (user.isEmpty()) {
            return back(site, "failed", back, clear);
        }
        ResponseCookie session;
        try {
            Account account = store.login(user.get().id(), user.get().name(), Instant.now());
            session = sessions.start(account, secure(site));
        } catch (RuntimeException e) {
            // 계정을 만들거나 로그인을 적지 못했다 (DB가 잠깐 안 되거나, 그 순간 다른 기기에서 계정을 지웠다): 오류 화면 대신 사이트로 돌려보낸다
            log.warn("discord login could not be stored: {}", e.getClass().getSimpleName());
            return back(site, "failed", back, clear);
        }
        return ResponseEntity.status(HttpStatus.FOUND)
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, clear.toString())
                .header(HttpHeaders.SET_COOKIE, session.toString())
                .location(URI.create(site + "/?login=ok" + (back.isEmpty() ? "" : "#" + back)))
                .build();
    }

    /** 이 브라우저만 로그아웃한다 */
    @PostMapping("/logout")
    public ResponseEntity<Me> logout(HttpServletRequest request) {
        ResponseEntity.BodyBuilder response = ResponseEntity.ok().cacheControl(CacheControl.noStore());
        // 로그인 쿠키를 가져온 요청에만 지우는 쿠키를 준다: 다른 사이트가 시킨 요청(쿠키가 안 붙는다)으로 남을 로그아웃시키지 못하게
        if (sessions.presented(request)) {
            response.header(HttpHeaders.SET_COOKIE, sessions.end(request, address.secure(request)).toString());
        }
        return response.body(me(Optional.empty()));
    }

    /** 사이트로 돌려보낸다. 까닭은 ?login= 에, 보던 화면은 # 뒤에 */
    private static ResponseEntity<Void> back(String site, String reason, String page, ResponseCookie clear) {
        ResponseEntity.BodyBuilder response = ResponseEntity.status(HttpStatus.FOUND).cacheControl(CacheControl.noStore());
        if (clear != null) {
            response.header(HttpHeaders.SET_COOKIE, clear.toString());
        }
        return response.location(URI.create(site + "/?login=" + reason + (page.isEmpty() ? "" : "#" + page))).build();
    }

    private static String loginValue(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies != null) {
            for (Cookie cookie : cookies) {
                if (LOGIN_COOKIE.equals(cookie.getName()) && cookie.getValue() != null && LOGIN_VALUE.matcher(cookie.getValue()).matches()) {
                    return cookie.getValue();
                }
            }
        }
        return null;
    }

    /** 걸린 시간으로 값을 알아내지 못하게 길이와 상관없이 끝까지 견준다 */
    private static boolean same(String expected, String given) {
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), given.getBytes(StandardCharsets.UTF_8));
    }

    private static ResponseCookie loginCookie(String value, Duration life, String site) {
        return ResponseCookie.from(LOGIN_COOKIE, value).httpOnly(true).secure(secure(site)).sameSite("Lax").path("/api/auth").maxAge(life).build();
    }

    static boolean secure(String site) {
        return site.startsWith("https://");
    }

    private static String redirectUri(String site) {
        return site + "/api/auth/discord/callback";
    }
}
