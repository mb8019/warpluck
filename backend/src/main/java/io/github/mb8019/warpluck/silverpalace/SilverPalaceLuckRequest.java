package io.github.mb8019.warpluck.silverpalace;

import java.util.List;

/**
 * 직접 적은 개막 기록. 캐릭터·동기 이름은 화면에만 두고 보내지 않는다.
 *
 * @param stacks 확정 획득 카운트를 따로 세는 배너 묶음마다 한 번까지
 */
public record SilverPalaceLuckRequest(List<StackInput> stacks) {

    /**
     * @param kind    LIMITED_CHARACTER(기간 한정 공연), LIMITED_WEAPON(기간 한정 독백), STANDARD_CHARACTER(상설 공연), STANDARD_WEAPON(상설 독백)
     * @param pickups 그 카운트가 세는 5성이 나온 개막이 각각 몇 번째였는지 (1~확정 횟수, 나온 순서)
     * @param current 마지막으로 나온 뒤 지금까지 쌓인 횟수 (0~확정 횟수-1)
     */
    public record StackInput(String kind, List<Integer> pickups, Integer current) {
    }
}
