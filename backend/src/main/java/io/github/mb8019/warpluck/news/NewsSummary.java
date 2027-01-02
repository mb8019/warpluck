package io.github.mb8019.warpluck.news;

import java.util.List;
import java.util.Map;

/**
 * 게임마다 지금 보이는 리딤코드·쿠폰, 다가오는 특별방송, 림버스 우편 보상의 번호. 사이트가 "새 소식" 꼬리표를 붙이는 데 쓴다
 * (방문자가 이미 본 번호는 브라우저에만 적어 두고, 서버는 누가 무엇을 봤는지 모른다).
 *
 * @param games 게임(genshin, starrail, zzz, wuwa, bluearchive, eternalreturn, silverpalace, trickcal, limbus, lostark) → 번호들
 */
public record NewsSummary(Map<String, Game> games) {

    /**
     * 한 게임의 번호. 아직 받지 못했거나 꺼져 있으면 null (빈 목록과 다르다: 사이트는 null이면 새 소식을 따지지 않는다)
     *
     * @param codes      리딤코드·쿠폰 (코드 그대로). 실버 팰리스는 같은 화면에 보이는 보상 소식의 글 번호도 넣는다
     * @param broadcasts 끝나지 않은 특별방송 (방송 번호)
     * @param rewards    받을 수 있는 림버스 우편 보상 (보상 번호)
     */
    public record Game(List<String> codes, List<String> broadcasts, List<String> rewards) {
    }
}
