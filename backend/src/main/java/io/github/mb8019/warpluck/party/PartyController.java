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
 * 로그인하면 파티가 모두 보이고 참가·탈퇴할 수 있다. 바꾸는 요청도 모두 지금 내 파티와 참가할 수 있는 파티 전부를 돌려준다 (화면이 그대로 바꿔 그린다)
 */
@RestController
@RequestMapping("/api/party")
public class PartyController {

    private static final int CHANGES_PER_MINUTE = 120;
    private static final int READS_PER_MINUTE = 60;
    public record PartiesView(List<PartyView> parties, List<PartyStore.Open> open) {
    }

    /** 시간·메모는 종합게임 파티에만, 보스(만들면서 같이 넣을 것)는 다른 파티에만 쓴다 */
    public record CreateRequest(String game, String name, String time, String memo, String boss, String period) {
    }

    /** 시간·메모는 종합게임 파티에만 쓴다 */
    public record EditRequest(String name, String time, String memo) {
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
            return PartyStore.ETC.equals(body.game())
                    ? store.create(account, body.game(), gameName(body.name()), playTime(body.time()), memo(body.memo()), now)
                    : store.create(account, body.game(), partyName(body.name()), body.boss() == null ? null : boss(body.boss(), body.period()), now);
        });
    }

    @PostMapping("/{party}/join")
    public ResponseEntity<PartiesView> join(@PathVariable String party, HttpServletRequest request) {
        return change(request, "자리가 없어요. 한 파티에는 " + PartyStore.MAX_MEMBERS + "명까지, 한 사람은 파티 " + PartyStore.MAX_PARTIES + "개까지 들어갈 수 있어요.",
                (account, now) -> store.join(account, party, now));
    }

    @PutMapping("/{party}")
    public ResponseEntity<PartiesView> edit(@PathVariable String party, @RequestBody EditRequest body, HttpServletRequest request) {
        return change(request, null, (account, now) -> {
            if (!store.isEtc(party)) {
                return store.rename(account, party, partyName(body.name()));
            }
            // 시간과 메모를 모르는 예전 화면은 이름만 보낸다: 적어 둔 것을 지우지 않는다 (지울 때는 빈 글을 보낸다)
            return body.time() == null && body.memo() == null
                    ? store.rename(account, party, gameName(body.name()))
                    : store.edit(account, party, gameName(body.name()), playTime(body.time()), memo(body.memo()));
        });
    }

    @DeleteMapping("/{party}")
    public ResponseEntity<PartiesView> delete(@PathVariable String party, HttpServletRequest request) {
        return change(request, null, (account, now) -> store.delete(account, party));
    }

    @DeleteMapping("/{party}/members/{member}")
    public ResponseEntity<PartiesView> removeMember(@PathVariable String party, @PathVariable String member, HttpServletRequest request) {
        return change(request, null, (account, now) -> store.removeMember(account, party, member));
    }

    @PostMapping("/{party}/bosses")
    public ResponseEntity<PartiesView> addBoss(@PathVariable String party, @RequestBody BossRequest body, HttpServletRequest request) {
        return change(request, "보스는 파티마다 " + PartyStore.MAX_BOSSES + "개까지 넣을 수 있어요.", (account, now) -> {
            PartyStore.NewBoss boss = boss(body.name(), body.period());
            return store.addBoss(account, party, boss.name(), boss.period(), now);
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
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new PartiesView(store.parties(account.id(), clock.instant()), store.open(account.id())));
    }

    private static String partyName(String name) {
        return PartyStore.clean(name, PartyStore.MAX_PARTY_NAME).orElseThrow(() -> bad("파티 이름은 1~" + PartyStore.MAX_PARTY_NAME + "자로 적어 주세요."));
    }

    private static PartyStore.NewBoss boss(String text, String period) {
        String name = PartyStore.clean(text, PartyStore.MAX_BOSS_NAME).orElseThrow(() -> bad("보스 이름은 1~" + PartyStore.MAX_BOSS_NAME + "자로 적어 주세요."));
        if (!PartyStore.WEEK.equals(period) && !PartyStore.MONTH.equals(period)) {
            throw bad("넣을 수 없는 보스예요.");
        }
        return new PartyStore.NewBoss(name, period);
    }

    private static String gameName(String name) {
        return PartyStore.clean(name, PartyStore.MAX_GAME_NAME).orElseThrow(() -> bad("게임 이름은 1~" + PartyStore.MAX_GAME_NAME + "자로 적어 주세요."));
    }

    private static String playTime(String time) {
        return optional(time, PartyStore.MAX_TIME, "시간은 " + PartyStore.MAX_TIME + "자까지 적을 수 있어요.");
    }

    private static String memo(String memo) {
        return optional(memo, PartyStore.MAX_MEMO, "메모는 " + PartyStore.MAX_MEMO + "자까지 적을 수 있어요.");
    }

    /** 안 적어도 되는 글. 비었으면 null, 길면 안내 */
    private static String optional(String text, int max, String tooLong) {
        if (text == null || text.isBlank()) {
            return null;
        }
        // 보이지 않는 글자뿐이면 안 적은 것과 같다
        return PartyStore.clean(text, max).orElseGet(() -> {
            if (text.length() > max) {
                throw bad(tooLong);
            }
            return null;
        });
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

    private static void limit(FixedWindowRateLimiter limiter, Account account) {
        if (!limiter.tryAcquire(account.id())) {
            throw new UserFacingException(HttpStatus.TOO_MANY_REQUESTS, "요청이 너무 많아요. 1분 뒤에 다시 시도해 주세요.");
        }
    }
}
