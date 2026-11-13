package io.github.mb8019.warpluck.limbus;

import java.time.Instant;
import java.util.List;

/**
 * 지금 우편으로 받을 수 있는 림버스 컴퍼니 보상 (마감이 가까운 것부터)
 *
 * @param rewards   받을 수 있는 보상 (기한이 지난 것은 뺀다)
 * @param checkedAt 마지막으로 받은 때 (아직 못 받았으면 null)
 * @param stale     최근 확인에 실패해서 예전에 받은 것을 보여 주는 중인지
 */
public record LimbusRewardList(List<Reward> rewards, Instant checkedAt, boolean stale) {

    /**
     * 보상 하나
     *
     * @param name   보상 이름 (공지에 없으면 null)
     * @param items  보상 ("광기 ×1,300")
     * @param target 지급 대상 (없으면 null)
     * @param from   받을 수 있게 되는 때 (없으면 null)
     * @param until  우편으로 받을 수 있는 마지막 때
     * @param notice 공지 제목
     * @param url    스팀 공지 (한국어)
     */
    public record Reward(String id, String name, String items, String target, Instant from, Instant until, String notice, String url) {
    }
}
