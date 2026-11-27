package io.github.mb8019.warpluck.plan;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.github.mb8019.warpluck.config.FixedWindowRateLimiter;
import io.github.mb8019.warpluck.config.UserFacingException;
import io.github.mb8019.warpluck.game.Game;
import jakarta.servlet.http.HttpServletRequest;

/**
 * 뽑기 계획: 지금 스택과 뽑을 횟수로 원하는 픽업을 얻을 확률을 계산한다. 바깥 요청 없이 바로 계산하고 아무것도 저장하지 않는다.
 * 값을 빼고 부르면 그 게임의 첫 배너(한정 캐릭터)에서 스택 0, 1개, 천장 횟수로 계산한다 (화면이 고를 수 있는 배너 목록을 같이 받는다)
 */
@RestController
public class PlanController {

    /** 화면이 칸을 고칠 때마다 다시 묻기 때문에 넉넉히 둔다 (계산으로 서버를 붙잡는 것만 막는다) */
    static final int REQUESTS_PER_MINUTE = 120;

    private final FixedWindowRateLimiter limiter = new FixedWindowRateLimiter(REQUESTS_PER_MINUTE);

    @GetMapping("/api/games/{game}/plan")
    public PullPlan plan(@PathVariable String game,
            @RequestParam(required = false) String banner,
            @RequestParam(defaultValue = "0") int pity,
            @RequestParam(defaultValue = "false") boolean guaranteed,
            @RequestParam(defaultValue = "1") int copies,
            @RequestParam(required = false) Integer pulls,
            HttpServletRequest request) {
        Game found = Game.fromSlug(game).orElseThrow(() -> new UserFacingException(HttpStatus.NOT_FOUND, "지원하지 않는 게임이에요."));
        if (!limiter.tryAcquire(request.getRemoteAddr())) {
            throw new UserFacingException(HttpStatus.TOO_MANY_REQUESTS, "계산 요청이 너무 많아요. 1분 뒤에 다시 시도해 주세요.");
        }
        try {
            // 횟수를 비우면 고른 배너의 천장 한 번
            int count = pulls != null ? pulls : PullPlanner.options(found).stream()
                    .filter(option -> banner == null || option.key().equals(banner)).findFirst().map(option -> option.maxPity() + 1).orElse(0);
            return PullPlanner.plan(found, banner, pity, guaranteed, copies, count);
        } catch (IllegalArgumentException e) {
            throw new UserFacingException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }
}
