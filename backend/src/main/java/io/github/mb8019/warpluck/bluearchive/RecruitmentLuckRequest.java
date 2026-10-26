package io.github.mb8019.warpluck.bluearchive;

import java.util.List;

/**
 * 직접 입력한 모집 기록. 학생 이름은 화면에만 두고 보내지 않는다.
 *
 * @param stacks 일반 모집 스택과 특별 스택(특별·페스 모집). 각각 한 번까지
 */
public record RecruitmentLuckRequest(List<StackInput> stacks) {

    /**
     * @param kind    NORMAL(일반 모집 스택) 또는 SPECIAL(특별 스택)
     * @param pickups 픽업 학생이 나온 모집이 각각 스택 몇 번째였는지 (1~200, 나온 순서)
     * @param current 마지막 픽업 이후 지금 쌓인 스택 (0~199)
     */
    public record StackInput(String kind, List<Integer> pickups, Integer current) {
    }
}
