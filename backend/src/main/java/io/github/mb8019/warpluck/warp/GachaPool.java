package io.github.mb8019.warpluck.warp;

import java.util.Arrays;
import java.util.Optional;

import io.github.mb8019.warpluck.luck.BannerModel;

/**
 * 워프 기록 API의 gacha_type별 배너 종류. 천장은 같은 종류의 배너끼리 이어지므로 이 단위로 분석한다.
 */
public enum GachaPool {

    CHARACTER_EVENT("11", "캐릭터 이벤트 워프", BannerModel.CHARACTER, true, true),
    LIGHT_CONE_EVENT("12", "광추 이벤트 워프", BannerModel.LIGHT_CONE, true, true),
    STANDARD("1", "정규 워프", BannerModel.CHARACTER, false, true),
    // 초심자 워프는 50회 안에 5성이 확정이라 운 계산에서 뺀다
    DEPARTURE("2", "초심자 워프", BannerModel.DEPARTURE, false, false);

    private final String gachaType;
    private final String label;
    private final BannerModel model;
    private final boolean hasFeatured;
    private final boolean scored;

    GachaPool(String gachaType, String label, BannerModel model, boolean hasFeatured, boolean scored) {
        this.gachaType = gachaType;
        this.label = label;
        this.model = model;
        this.hasFeatured = hasFeatured;
        this.scored = scored;
    }

    public static Optional<GachaPool> fromGachaType(String gachaType) {
        return Arrays.stream(values()).filter(pool -> pool.gachaType.equals(gachaType)).findFirst();
    }

    public String gachaType() {
        return gachaType;
    }

    public String label() {
        return label;
    }

    public BannerModel model() {
        return model;
    }

    public boolean hasFeatured() {
        return hasFeatured;
    }

    public boolean scored() {
        return scored;
    }
}
