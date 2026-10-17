package io.github.mb8019.warpluck.analysis;

/** 이벤트 배너 5성의 픽업 판정 */
public enum Outcome {
    /** 50/50(광추는 75/25) 승리 */
    WON,
    /** 픽뚫: 상시 5성이 나옴, 다음 5성은 픽업 확정 */
    LOST,
    /** 직전 픽뚫로 확정된 픽업 */
    GUARANTEED,
    /** 기록 시작 전 상태를 몰라서 판정 불가 */
    UNKNOWN,
    /** 픽업이 없는 배너 */
    NONE
}
