package io.github.mb8019.warpluck.party;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.function.BiFunction;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.CacheControl;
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

import io.github.mb8019.warpluck.account.Account;
import io.github.mb8019.warpluck.account.Sessions;
import io.github.mb8019.warpluck.config.FixedWindowRateLimiter;
import io.github.mb8019.warpluck.config.UserFacingException;
import io.github.mb8019.warpluck.party.PartyStore.Result;

/**
 * 보스 파티: 같이 잡을 보스를 정하고, 이번 주에 갈 보스와 잡은 보스를 파티원이 같이 본다. 모두 로그인 쿠키가 있어야 한다.
 * 바꾸는 요청도 모두 지금 내 파티 전부를 돌려준다 (화면이 그대로 바꿔 그린다). 초대 값은 주소에 싣지 않는다 (서버 기록에 남지 않게)
 */
@RestController
@RequestMapping("/api/party")
public class PartyController {

    private static final int CHANGES_PER_MINUTE = 120;
    private static final int READS_PER_MINUTE = 60;
    /** 초대 값을 맞혀 보지 못하게 적게 센다 */
    private static final int INVITES_PER_MINUTE = 20;

    public record PartiesView(List<PartyView> parties) {
    }

    public record CreateRequest(String game, String name) {
    }

    public record NameRequest(String name) {
    }

    public record InviteRequest(String invite) {
    }

    public record BossRequest(String name, String period) {
    }

    public record CheckRequest(Boolean on) {
    }

    private final Sessions sessions;
    private final PartyStore store;
    private final Clock clock;
    private final FixedWindowRateLimiter changes = new FixedWindowRateLimiter(CHANGES_PER_MINUTE);
    private final FixedWindowRateLimiter reads = new FixedWindowRateLimiter(READS_PER_MINUTE);
    private final FixedWindowRateLimiter invites = new FixedWindowRateLimiter(INVITES_PER_MINUTE);

    @Autowired
    public PartyController(Sessions sessions, PartyStore store) {
        this(sessions, store, Clock.systemUTC());
    }

    PartyController(Sessions sessions, PartyStore store, Clock clock) {
        this.sessions = sessions;
        this.store = store;
        this.clock = clock;
    }

    @GetMapping
    public ResponseEntity<PartiesView> parties(HttpServletRequest request) {
        Account account = sessions.require(request);
        limit(reads, account);
        return view(account);
    }

    @PostMapping
    public ResponseEntity<PartiesView> create(@RequestBody CreateRequest body, HttpServletRequest request) {
        return change(request, "파티는 " + PartyStore.MAX_PARTIES + "개까지 들어갈 수 있어요.", (account, now) -> {
            if (!PartyStore.isGame(body.game())) {
                throw bad("게임을 골라 주세요.");
            }
            return store.create(account, body.game(), partyName(body.name()), now);
        });
    }

    /** 초대 링크를 열었을 때, 들어가기 전에 어느 파티인지 보여 준다 */
    @PostMapping("/invited")
    public ResponseEntity<PartyStore.Invited> invited(@RequestBody InviteRequest body, HttpServletRequest request) {
        Account account = sessions.require(request);
        limit(invites, account);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(store.invited(account.id(), body.invite()).orElseThrow(PartyController::badInvite));
    }

    @PostMapping("/join")
    public ResponseEntity<PartiesView> join(@RequestBody InviteRequest body, HttpServletRequest request) {
        Account account = sessions.require(request);
        limit(invites, account);
        Result result = store.join(account.id(), body.invite(), clock.instant());
        if (result == Result.NOT_FOUND) {
            throw badInvite();
        }
        if (result == Result.FULL) {
            throw new UserFacingException(HttpStatus.CONFLICT,
                    "자리가 없어요. 한 파티에는 " + PartyStore.MAX_MEMBERS + "명까지, 한 사람은 파티 " + PartyStore.MAX_PARTIES + "개까지 들어갈 수 있어요.");
        }
        return view(account);
    }

    @PutMapping("/{party}")
    public ResponseEntity<PartiesView> rename(@PathVariable String party, @RequestBody NameRequest body, HttpServletRequest request) {
        return change(request, null, (account, now) -> store.rename(account, party, partyName(body.name())));
    }

    @DeleteMapping("/{party}")
    public ResponseEntity<PartiesView> delete(@PathVariable String party, HttpServletRequest request) {
        return change(request, null, (account, now) -> store.delete(account, party));
    }

    @PostMapping("/{party}/invite")
    public ResponseEntity<PartiesView> renewInvite(@PathVariable String party, HttpServletRequest request) {
        return change(request, null, (account, now) -> store.renewInvite(account, party));
    }

    @DeleteMapping("/{party}/members/{member}")
    public ResponseEntity<PartiesView> removeMember(@PathVariable String party, @PathVariable String member, HttpServletRequest request) {
        return change(request, null, (account, now) -> store.removeMember(account, party, member));
    }

    @PostMapping("/{party}/bosses")
    public ResponseEntity<PartiesView> addBoss(@PathVariable String party, @RequestBody BossRequest body, HttpServletRequest request) {
        return change(request, "보스는 파티마다 " + PartyStore.MAX_BOSSES + "개까지 넣을 수 있어요.", (account, now) -> {
            String name = PartyStore.clean(body.name(), PartyStore.MAX_BOSS_NAME)
                    .orElseThrow(() -> bad("보스 이름은 1~" + PartyStore.MAX_BOSS_NAME + "자로 적어 주세요."));
            if (!PartyStore.WEEK.equals(body.period()) && !PartyStore.MONTH.equals(body.period())) {
                throw bad("넣을 수 없는 보스예요.");
            }
            return store.addBoss(account, party, name, body.period(), now);
        });
    }

    @DeleteMapping("/{party}/bosses/{boss}")
    public ResponseEntity<PartiesView> removeBoss(@PathVariable String party, @PathVariable String boss, HttpServletRequest request) {
        return change(request, null, (account, now) -> store.removeBoss(account, party, boss));
    }

    @PutMapping("/{party}/bosses/{boss}/going")
    public ResponseEntity<PartiesView> setGoing(@PathVariable String party, @PathVariable String boss, @RequestBody CheckRequest body, HttpServletRequest request) {
        return change(request, null, (account, now) -> store.setGoing(account, party, boss, on(body), now));
    }

    @PutMapping("/{party}/bosses/{boss}/cleared")
    public ResponseEntity<PartiesView> setCleared(@PathVariable String party, @PathVariable String boss, @RequestBody CheckRequest body, HttpServletRequest request) {
        return change(request, null, (account, now) -> store.setCleared(account, party, boss, on(body), now));
    }

    private ResponseEntity<PartiesView> change(HttpServletRequest request, String full, BiFunction<String, Instant, Result> action) {
        Account account = sessions.require(request);
        limit(changes, account);
        switch (action.apply(account.id(), clock.instant())) {
            case NOT_FOUND -> throw new UserFacingException(HttpStatus.NOT_FOUND, "파티나 보스를 찾지 못했어요. 그 사이 없어졌을 수 있어요.");
            case NOT_LEADER -> throw new UserFacingException(HttpStatus.FORBIDDEN, "파티장만 할 수 있어요.");
            case FULL -> throw new UserFacingException(HttpStatus.CONFLICT, full);
            case OK -> {
            }
        }
        return view(account);
    }

    private ResponseEntity<PartiesView> view(Account account) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new PartiesView(store.parties(account.id(), clock.instant())));
    }

    private static String partyName(String name) {
        return PartyStore.clean(name, PartyStore.MAX_PARTY_NAME).orElseThrow(() -> bad("파티 이름은 1~" + PartyStore.MAX_PARTY_NAME + "자로 적어 주세요."));
    }

    private static boolean on(CheckRequest body) {
        if (body.on() == null) {
            throw bad("체크할 수 없는 값이에요.");
        }
        return body.on();
    }

    private static UserFacingException bad(String message) {
        return new UserFacingException(HttpStatus.BAD_REQUEST, message);
    }

    private static UserFacingException badInvite() {
        return new UserFacingException(HttpStatus.NOT_FOUND, "쓸 수 없는 초대 링크예요. 파티장이 링크를 새로 만들었거나 파티가 없어졌을 수 있어요.");
    }

    private static void limit(FixedWindowRateLimiter limiter, Account account) {
        if (!limiter.tryAcquire(account.id())) {
            throw new UserFacingException(HttpStatus.TOO_MANY_REQUESTS, "요청이 너무 많아요. 1분 뒤에 다시 시도해 주세요.");
        }
    }
}
