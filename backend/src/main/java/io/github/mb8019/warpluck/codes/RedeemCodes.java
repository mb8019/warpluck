package io.github.mb8019.warpluck.codes;

import java.time.Instant;
import java.util.List;

/**
 * 한 게임의 리딤코드 목록.
 *
 * @param supported 이 게임의 목록을 제공하는지 (명조는 아직 없다)
 * @param codes     지금 쓸 수 있는 코드 (새로 들어온 것이 위)
 * @param checkedAt 마지막으로 목록을 받은 시각. 받은 적이 없으면 null
 * @param stale     최근 갱신에 실패해서 예전에 받은 목록을 보여 주는 중인지
 */
public record RedeemCodes(String game, boolean supported, List<Code> codes, Instant checkedAt, boolean stale) {

    /**
     * @param rewards   보상 (알 수 없으면 비어 있다)
     * @param redeemUrl 공식 교환 페이지 (코드가 채워진 채로 열린다)
     */
    public record Code(String code, List<String> rewards, String redeemUrl) {
    }
}
