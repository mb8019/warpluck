package io.github.mb8019.warpluck.silverpalace;

import java.util.List;

import io.github.mb8019.warpluck.plan.PullPlan;
import io.github.mb8019.warpluck.plan.PullPlanner;

/**
 * 실버 팰리스 뽑기 계획: 기간 한정 공연(한정 5성 캐릭터)과 기간 한정 독백(한정 5성 동기).
 *
 * <p>다른 게임과 달리 "픽뚫"이 없다: 확정 획득 카운트가 한정 5성만 세기 때문에(한정이 아닌 5성이 나와도 카운트는 그대로 쌓인다),
 * 카운트가 세는 것이 곧 원하는 픽업이다. 그래서 늘 픽업인 배너(명조 무기)와 같은 계산을 쓴다.
 * 목표 개수: 캐릭터는 7개(공지: 같은 5성 캐릭터의 2~7번째는 「자질」), 동기는 다른 게임처럼 5개까지로 둔다(공지에 한도가 없다)
 */
public final class SilverPalacePlan {

    static final String GAME = "silverpalace";

    static final List<PullPlan.Option> OPTIONS = SilverPalaceGacha.BANNERS.stream().filter(SilverPalaceGacha.Banner::limited)
            .map(banner -> new PullPlan.Option(banner.kind(), banner.label(), banner.weapon(),
                    banner.weapon() ? PullPlanner.MAX_WEAPON_COPIES : PullPlanner.MAX_CHARACTER_COPIES, banner.hardPity() - 1, 1.0, false))
            .toList();

    private SilverPalacePlan() {
    }

    /**
     * @param banner null이면 기간 한정 공연
     * @param pulls  null이면 고른 배너의 확정 횟수 한 번
     * @throws IllegalArgumentException 값이 범위를 벗어나면 (메시지는 화면에 그대로 보여 줘도 된다)
     */
    public static PullPlan plan(String banner, int pity, int copies, Integer pulls) {
        int count = pulls != null ? pulls
                : OPTIONS.stream().filter(option -> banner == null || option.key().equals(banner)).findFirst().map(option -> option.maxPity() + 1).orElse(0);
        return PullPlanner.plan(GAME, OPTIONS, key -> SilverPalaceGacha.banner(key).orElseThrow().model(), banner, pity, false, copies, count);
    }
}
