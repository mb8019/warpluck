package io.github.mb8019.warpluck.api;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.github.mb8019.warpluck.account.Account;
import io.github.mb8019.warpluck.account.AccountStore;
import io.github.mb8019.warpluck.account.Sessions;
import io.github.mb8019.warpluck.config.UserFacingException;
import io.github.mb8019.warpluck.job.JobService;
import io.github.mb8019.warpluck.job.JobView;
import io.github.mb8019.warpluck.store.LinkedPlayer;
import io.github.mb8019.warpluck.store.Memo;
import io.github.mb8019.warpluck.store.PlayerListing;

/**
 * 작업 id는 요청한 사람만 아는 무작위 값이라, 이 id가 있어야 결과 조회·저장·삭제·연결을 할 수 있다.
 * 로그인한 사람이 저장하면 그 UID를 계정에도 넣는다 (다음부터 "내 UID"에서 고를 수 있다)
 */
@RestController
@RequestMapping("/api/jobs")
public class JobController {

    private final JobService jobService;
    private final Sessions sessions;
    private final AccountStore accounts;

    public JobController(JobService jobService, Sessions sessions, AccountStore accounts) {
        this.jobService = jobService;
        this.sessions = sessions;
        this.accounts = accounts;
    }

    @GetMapping("/{id}")
    public JobView get(@PathVariable String id, HttpServletRequest request) {
        return mine(jobService.get(id), request);
    }

    /** 받아온 기록을 UID로 저장한다. 이후에는 UID만 입력해도 결과를 볼 수 있고, 불러올 때마다 새 기록이 쌓인다 */
    @PostMapping("/{id}/save")
    public JobView save(@PathVariable String id, @Valid @RequestBody(required = false) ListingRequest listing, HttpServletRequest request) {
        // 본문 없이 저장하면(여러 게임을 한꺼번에 저장할 때) 메모 없이 저장한다. 저장한 계정은 목록에 올라간다
        JobView saved = jobService.save(id, listing == null ? null : new PlayerListing(listing.listed(), Memo.clean(listing.memo()), null));
        // 로그인해 있으면 계정에도 넣는다. 자리가 없어 못 넣어도 저장은 된 것이다 (화면에 "내 계정에 넣기"가 남는다)
        Optional<Account> account = sessions.current(request);
        account.ifPresent(found -> jobService.savedPlayer(id)
                .ifPresent(player -> accounts.addPlayer(found.id(), player.game(), player.uid(), Instant.now())));
        return mine(saved, account);
    }

    /** 저장한 계정을 운 비교 목록에 올리거나 내리고, 목록에서 UID 아래에 보일 메모를 바꾼다 */
    @PutMapping("/{id}/listing")
    public JobView listing(@PathVariable String id, @Valid @RequestBody ListingRequest listing, HttpServletRequest request) {
        return mine(jobService.listing(id, listing.listed(), Memo.clean(listing.memo())), request);
    }

    @DeleteMapping("/{id}/saved")
    public JobView deleteSaved(@PathVariable String id, HttpServletRequest request) {
        return mine(jobService.deleteSaved(id), request);
    }

    /** 이미 UID로 저장돼 있는 결과를 로그인한 계정에 넣는다 (로그인하기 전에 저장했거나, 저장해 둔 계정을 다시 불러왔을 때) */
    @PostMapping("/{id}/mine")
    public JobView claim(@PathVariable String id, HttpServletRequest request) {
        Account account = sessions.require(request);
        JobView view = jobService.get(id);
        LinkedPlayer player = jobService.savedPlayer(id)
                .orElseThrow(() -> new UserFacingException(HttpStatus.CONFLICT, "먼저 UID로 저장해 주세요."));
        if (!accounts.addPlayer(account.id(), player.game(), player.uid(), Instant.now())) {
            // 자리가 없거나, 그 사이 저장한 기록이 지워졌다
            throw new UserFacingException(HttpStatus.CONFLICT, accounts.players(account.id()).size() >= AccountStore.MAX_PLAYERS
                    ? "계정에 넣지 못했어요. UID는 %d개까지 넣을 수 있어요.".formatted(AccountStore.MAX_PLAYERS)
                    : "계정에 넣지 못했어요. 저장한 기록이 지워졌으면 다시 저장해 주세요.");
        }
        return mine(view, Optional.of(account));
    }

    /** 이 UID를 로그인한 계정에서 뺀다. UID로 저장한 기록은 그대로 둔다 */
    @DeleteMapping("/{id}/mine")
    public JobView unclaim(@PathVariable String id, HttpServletRequest request) {
        Account account = sessions.require(request);
        JobView view = jobService.get(id);
        jobService.savedPlayer(id).ifPresent(player -> accounts.removePlayer(account.id(), player.game(), player.uid()));
        return mine(view, Optional.of(account));
    }

    /** 같이 불러와 저장한 게임 계정들을 잇는다. 이후에는 한 게임 UID만 넣어도 다른 게임 결과를 같이 불러온다 */
    @PostMapping("/link")
    public List<JobView> link(@Valid @RequestBody LinkRequest body, HttpServletRequest request) {
        Optional<Account> account = sessions.current(request);
        return jobService.link(body.ids()).stream().map(view -> mine(view, account)).toList();
    }

    /** 이 작업의 계정을 묶음에서 뺀다 */
    @DeleteMapping("/{id}/link")
    public JobView unlink(@PathVariable String id, HttpServletRequest request) {
        return mine(jobService.unlink(id), request);
    }

    /** 저장된 결과에만, 로그인한 사람의 계정에 그 UID가 들어 있는지를 붙인다 (받는 중에는 묻지 않는다: 1초마다 오는 요청이다) */
    private JobView mine(JobView view, HttpServletRequest request) {
        return view.saved() == null ? view : mine(view, sessions.current(request));
    }

    private JobView mine(JobView view, Optional<Account> account) {
        if (view.saved() == null || account.isEmpty()) {
            return view;
        }
        boolean owned = jobService.savedPlayer(view.id())
                .map(player -> accounts.owns(account.get().id(), player.game(), player.uid()))
                .orElse(false);
        return view.withMine(owned);
    }
}
