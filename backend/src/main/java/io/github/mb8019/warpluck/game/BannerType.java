package io.github.mb8019.warpluck.game;

import java.util.Set;

import io.github.mb8019.warpluck.luck.BannerModel;

/**
 * 천장을 공유하는 배너 묶음 하나. 분석은 이 단위로 한다.
 *
 * @param key         API 응답에 쓰는 고정 키 (예: CHARACTER_EVENT)
 * @param queryValue  기록 API에 배너를 고를 때 보내는 값
 * @param recordTypes 응답 기록의 gacha_type 중 이 배너에 속하는 값 (원신은 301과 400이 천장을 공유)
 * @param itemKind    픽뚫일 때 나오는 상시 아이템 종류 (캐릭터 / 무기·광추·W-엔진)
 * @param hasFeatured 픽업(50/50, 75/25) 판정이 있는 배너인지
 * @param scored      운 계산 대상인지 (초심자 배너는 확정 보상이라 제외)
 */
public record BannerType(
        String key,
        String label,
        String queryValue,
        Set<String> recordTypes,
        BannerModel model,
        ItemKind itemKind,
        boolean hasFeatured,
        boolean scored) {

    /** 상시 배너(상시 기원·상시 워프·일반 채널, 명조는 캐릭터·무기 상시 튜닝)인지. 종합 운을 이 배너를 뺀 결과로도 따로 낸다 */
    public boolean standard() {
        return key.startsWith("STANDARD");
    }
}
