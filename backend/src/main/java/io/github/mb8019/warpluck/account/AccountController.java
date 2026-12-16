package io.github.mb8019.warpluck.account;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import tools.jackson.databind.json.JsonMapper;

import io.github.mb8019.warpluck.config.FixedWindowRateLimiter;
import io.github.mb8019.warpluck.config.UserFacingException;

/**
 * 로그인한 계정에 둔 것: 리딤코드·쿠폰 사용완료 표시, 넣어 둔 UID, 화면 자료(일퀘 체크 등). 모두 로그인 쿠키가 있어야 하고, 자기 계정 것만 보고 바꾼다.
 * 답은 브라우저나 중간 장비가 담아 두지 않게 한다 (no-store)
 */
@RestController
@RequestMapping("/api/account")
public class AccountController {

    /** 계정마다 1분에 바꿀 수 있는 횟수 (코드 목록을 빠르게 체크해도 닿지 않는 값) */
    private static final int CHANGES_PER_MINUTE = 120;
    private static final int READS_PER_MINUTE = 120;
    /** 합치기는 한 번에 수천 줄을 쓸 수 있어서 따로, 적게 센다 (로그인한 뒤나 끊겼다 이어졌을 때만 부른다) */
    private static final int MERGES_PER_MINUTE = 10;
    /** 합치기 요청 하나가 실을 수 있는 게임 수와 게임마다의 코드 수 (넘으면 거절한다: 화면은 이만큼 보내지 않는다) */
    private static final int MAX_MERGED_GAMES = 40;
    private static final int MAX_MERGED_CODES = 400;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * @param name    디스코드에서 보이는 이름
     * @param codes   게임 → 사용완료로 표시한 코드 (체크한 순서)
     * @param players 넣어 둔 UID (넣은 순서)
     */
    public record AccountView(String name, Map<String, List<String>> codes, List<AccountPlayer> players) {
    }

    public record CodesView(Map<String, List<String>> codes) {
    }

    public record UsedRequest(String game, String code, boolean used) {
    }

    public record MergeRequest(Map<String, List<String>> codes) {
    }

    /**
     * @param owner    이 계정을 가리키는 표시 (계정 번호의 해시 앞부분). 화면이 "이 브라우저가 마지막으로 맞춘 계정"과 같은지 볼 때 쓴다
     * @param settings 이름 → 값
     */
    public record SettingsView(String owner, Map<String, AccountStore.Setting> settings) {
    }

    /**
     * @param name 이름 (checklist.v1 …)
     * @param rev  화면이 마지막으로 본 번호 (처음이면 0이나 비움)
     * @param body 저장할 값 (JSON 글)
     */
    public record SettingRequest(String name, Long rev, String body) {
    }

    /**
     * @param saved 저장했는지. false면 다른 기기가 먼저 고쳐서 저장하지 않았다
     * @param rev   지금 계정의 번호
     * @param body  저장하지 않았을 때, 지금 계정에 있는 값
     */
    public record SettingSavedView(boolean saved, long rev, String body) {
    }

    private final Sessions sessions;
    private final AccountStore store;
    private final SiteAddress address;
    private final FixedWindowRateLimiter changes = new FixedWindowRateLimiter(CHANGES_PER_MINUTE);
    private final FixedWindowRateLimiter reads = new FixedWindowRateLimiter(READS_PER_MINUTE);
    private final FixedWindowRateLimiter merges = new FixedWindowRateLimiter(MERGES_PER_MINUTE);

    public AccountController(Sessions sessions, AccountStore store, SiteAddress address) {
        this.sessions = sessions;
        this.store = store;
        this.address = address;
    }

    @GetMapping
    public ResponseEntity<AccountView> account(HttpServletRequest request) {
        Account account = sessions.require(request);
        limit(reads, account);
        return fresh(view(account));
    }

    /** 코드 하나의 사용완료 표시를 켜거나 끈다 */
    @PutMapping("/codes")
    public ResponseEntity<CodesView> setUsed(@RequestBody UsedRequest body, HttpServletRequest request) {
        Account account = sessions.require(request);
        limit(changes, account);
        if (!store.setUsed(account.id(), body.game(), body.code(), body.used(), Instant.now())) {
            throw new UserFacingException(HttpStatus.BAD_REQUEST, "표시할 수 없는 코드예요.");
        }
        return fresh(new CodesView(store.usedCodes(account.id())));
    }

    /** 이 브라우저에 있던 표시를 계정의 표시에 더한다 (로그인한 뒤 한 번) */
    @PostMapping("/codes/merge")
    public ResponseEntity<CodesView> merge(@RequestBody MergeRequest body, HttpServletRequest request) {
        Account account = sessions.require(request);
        limit(merges, account);
        Map<String, List<String>> codes = body.codes() == null ? Map.of() : body.codes();
        if (codes.size() > MAX_MERGED_GAMES || codes.values().stream().anyMatch(list -> list != null && list.size() > MAX_MERGED_CODES)) {
            throw new UserFacingException(HttpStatus.BAD_REQUEST, "표시가 너무 많아요.");
        }
        store.mergeUsed(account.id(), codes, Instant.now());
        return fresh(new CodesView(store.usedCodes(account.id())));
    }

    /** 계정에 둔 화면 자료 전부 (일퀘 체크, 버전 재화에서 고른 것, 직접 적는 계획·기록) */
    @GetMapping("/settings")
    public ResponseEntity<SettingsView> settings(HttpServletRequest request) {
        Account account = sessions.require(request);
        limit(reads, account);
        return fresh(new SettingsView(Sessions.hash(account.id()).substring(0, 16), store.settings(account.id())));
    }

    /** 화면 자료 하나를 저장한다. 화면이 알던 번호가 계정의 번호와 다르면(다른 기기가 먼저 고쳤다) 저장하지 않고 지금 값을 돌려준다 */
    @PutMapping("/settings")
    public ResponseEntity<SettingSavedView> saveSetting(@RequestBody SettingRequest body, HttpServletRequest request) {
        Account account = sessions.require(request);
        limit(changes, account);
        if (!isJsonObject(body.body())) {
            throw new UserFacingException(HttpStatus.BAD_REQUEST, "저장할 수 없는 값이에요.");
        }
        AccountStore.SettingSaved result = store.saveSetting(account.id(), body.name(), body.body(), body.rev() == null ? 0 : body.rev(), Instant.now())
                .orElseThrow(() -> new UserFacingException(HttpStatus.BAD_REQUEST, "저장할 수 없는 값이에요."));
        return fresh(new SettingSavedView(result.saved(), result.current().rev(), result.saved() ? null : result.current().body()));
    }

    /** 화면이 저장하는 값은 모두 JSON 객체다. 다른 것은 받지 않는다 */
    private static boolean isJsonObject(String text) {
        if (text == null || text.length() > AccountStore.MAX_SETTING_LENGTH) {
            return false;
        }
        try {
            return JSON.readTree(text).isObject();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 넣어 둔 UID를 계정에서 뺀다. UID로 저장한 기록은 그대로 남는다 */
    @DeleteMapping("/players/{game}/{uid}")
    public ResponseEntity<AccountView> removePlayer(@PathVariable String game, @PathVariable String uid, HttpServletRequest request) {
        Account account = sessions.require(request);
        limit(changes, account);
        store.removePlayer(account.id(), game, uid);
        return fresh(view(account));
    }

    /** 계정을 지운다: 사용완료 표시, 넣어 둔 UID 목록, 모든 브라우저의 로그인이 지워진다. UID로 저장한 기록은 남는다 */
    @DeleteMapping
    public ResponseEntity<AuthController.Me> delete(HttpServletRequest request) {
        Account account = sessions.require(request);
        limit(changes, account);
        store.delete(account.id());
        // 쿠키도 지운다 (계정이 없어졌으니 서버에는 이미 남은 것이 없다)
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, sessions.end(request, address.secure(request)).toString())
                .body(new AuthController.Me(true, null));
    }

    private AccountView view(Account account) {
        return new AccountView(account.name(), store.usedCodes(account.id()), store.players(account.id()));
    }

    private static void limit(FixedWindowRateLimiter limiter, Account account) {
        if (!limiter.tryAcquire(account.id())) {
            throw new UserFacingException(HttpStatus.TOO_MANY_REQUESTS, "요청이 너무 많아요. 1분 뒤에 다시 시도해 주세요.");
        }
    }

    private static <T> ResponseEntity<T> fresh(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
