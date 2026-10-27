package io.github.mb8019.warpluck.ggst;

import java.util.List;

/**
 * 닉네임 검색 결과. puddle.farm은 캐릭터마다 한 줄씩 주어서 플레이어별로 묶는다.
 *
 * @param players 이름이 똑같은 플레이어가 먼저, 그다음 레이팅 높은 순
 */
public record GgstSearch(String query, List<Player> players) {

    /** @param characters 레이팅 높은 순 */
    public record Player(String id, String name, List<Character> characters) {
    }

    /** @param code 두 글자 캐릭터 코드 (예: SO) */
    public record Character(String code, String name, GgstRank rank) {
    }
}
