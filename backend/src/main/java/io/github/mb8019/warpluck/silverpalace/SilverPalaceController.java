package io.github.mb8019.warpluck.silverpalace;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.github.mb8019.warpluck.codes.RedeemCodes;
import io.github.mb8019.warpluck.config.FixedWindowRateLimiter;
import io.github.mb8019.warpluck.config.UserFacingException;
import io.github.mb8019.warpluck.plan.PullPlan;
import jakarta.servlet.http.HttpServletRequest;

/** 실버 팰리스 */
@RestController
@RequestMapping("/api/silverpalace")
public class SilverPalaceController {

    /** 화면이 칸을 고칠 때마다 다시 계산하므로 넉넉히 둔다 (계산으로 서버를 붙잡는 것만 막는다) */
    static final int LUCK_REQUESTS_PER_MINUTE = 60;
    static final int PLAN_REQUESTS_PER_MINUTE = 120;

    private final SilverPalaceCodeService codes;
    private final SilverPalaceProperties properties;
    private final SilverPalaceRewardService rewards;
    private final SilverPalaceRewardProperties rewardProperties;
    private final FixedWindowRateLimiter luckLimiter = new FixedWindowRateLimiter(LUCK_REQUESTS_PER_MINUTE);
    private final FixedWindowRateLimiter planLimiter = new FixedWindowRateLimiter(PLAN_REQUESTS_PER_MINUTE);

    public SilverPalaceController(SilverPalaceCodeService codes, SilverPalaceProperties properties, SilverPalaceRewardService rewards,
            SilverPalaceRewardProperties rewardProperties) {
        this.codes = codes;
        this.properties = properties;
        this.rewards = rewards;
        this.rewardProperties = rewardProperties;
    }

    /** 지금 쓸 수 있는 리딤코드 (공식 공지로 확인해 넣어 둔 목록) */
    @GetMapping("/codes")
    public RedeemCodes codes() {
        if (!properties.enabled()) {
            throw new UserFacingException(HttpStatus.SERVICE_UNAVAILABLE, "지금은 실버 팰리스 리딤코드를 볼 수 없어요.");
        }
        return codes.codesForPage();
    }

    /** 공식 유튜브 게시물의 보상 소식 (받아 둔 것만 돌려준다) */
    @GetMapping("/rewards")
    public SilverPalaceRewardList rewards() {
        if (!rewardProperties.enabled()) {
            throw new UserFacingException(HttpStatus.SERVICE_UNAVAILABLE, "지금은 실버 팰리스 보상 소식을 볼 수 없어요.");
        }
        return rewards.rewards();
    }

    /** 직접 적은 개막 기록의 운. 바깥에 묻지 않고 바로 계산하며 아무것도 저장하지 않는다 */
    @PostMapping("/luck")
    public SilverPalaceLuck.Result luck(@RequestBody SilverPalaceLuckRequest request, HttpServletRequest servletRequest) {
        if (!luckLimiter.tryAcquire(servletRequest.getRemoteAddr())) {
            throw new UserFacingException(HttpStatus.TOO_MANY_REQUESTS, "계산 요청이 너무 많아요. 1분 뒤에 다시 시도해 주세요.");
        }
        return SilverPalaceLuck.calculate(request);
    }

    /**
     * 뽑기 계획: 지금 횟수와 뽑을 횟수로 한정 5성을 얻을 확률. 다른 게임의 뽑기 계획(/api/games/{game}/plan)과 같은 모양이다.
     * 값을 빼고 부르면 기간 한정 공연에서 횟수 0, 1개, 확정 횟수로 계산한다
     */
    @GetMapping("/plan")
    public PullPlan plan(@RequestParam(required = false) String banner,
            @RequestParam(defaultValue = "0") int pity,
            @RequestParam(defaultValue = "1") int copies,
            @RequestParam(required = false) Integer pulls,
            HttpServletRequest servletRequest) {
        if (!planLimiter.tryAcquire(servletRequest.getRemoteAddr())) {
            throw new UserFacingException(HttpStatus.TOO_MANY_REQUESTS, "계산 요청이 너무 많아요. 1분 뒤에 다시 시도해 주세요.");
        }
        try {
            return SilverPalacePlan.plan(banner, pity, copies, pulls);
        } catch (IllegalArgumentException e) {
            throw new UserFacingException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }
}
