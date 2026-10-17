package io.github.mb8019.warpluck.warp;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/** 워프 기록 API 응답. 숫자도 문자열로 내려온다. */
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

        WarpRecord toRecord() {
            return new WarpRecord(id, uid, gachaType, gachaId, itemId, name, itemType, parseRank(rankType), time);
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
