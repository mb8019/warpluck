package io.github.mb8019.warpluck.gacha;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import io.github.mb8019.warpluck.game.BannerType;

/** 뽑기 기록 API 응답. 숫자도 문자열로 내려온다. */
@JsonIgnoreProperties(ignoreUnknown = true)
record HoyoResponse(int retcode, String message, Data data) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Data(List<Item> list) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Item(
            String id,
            String uid,
            @JsonProperty("gacha_type") String gachaType,
            @JsonProperty("gacha_id") String gachaId,
            @JsonProperty("item_id") String itemId,
            String name,
            @JsonProperty("item_type") String itemType,
            @JsonProperty("rank_type") String rankType,
            String time) {

        /**
         * 어떤 배너를 조회해서 받은 기록인지 알고 있으므로, 응답의 gacha_type이 그 배너의 값이 아니면
         * (예: 세부 배너 번호) 조회한 배너 값으로 맞춘다. 원신 400처럼 배너에 속한 값은 그대로 둔다.
         */
        GachaRecord toRecord(BannerType banner) {
            String type = banner.recordTypes().contains(gachaType) ? gachaType : banner.queryValue();
            return new GachaRecord(id, uid, type, gachaId, itemId, name, itemType, parseRank(rankType), time);
        }
    }

    static int parseRank(String rankType) {
        try {
            return Integer.parseInt(rankType.strip());
        } catch (RuntimeException e) {
            return 0;
        }
    }
}
