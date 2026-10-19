package io.github.mb8019.warpluck.gacha;

import java.util.List;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import io.github.mb8019.warpluck.config.UserFacingException;
import io.github.mb8019.warpluck.game.BannerType;

/** 뽑기 기록 API 응답. 숫자도 문자열로 내려온다. */
@JsonIgnoreProperties(ignoreUnknown = true)
record HoyoResponse(int retcode, String message, Data data) {

    private static final Pattern VALID_ID = Pattern.compile("\\d{1,32}");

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
            int rank = rankType == null ? 0 : parseRank(rankType);
            // id는 저장할 때 키이자 정렬 기준이라, 숫자가 아니거나 등급이 이상하면 받은 기록 전체를 믿지 않는다
            if (id == null || !VALID_ID.matcher(id).matches() || rank < 1 || rank > 9) {
                throw new UserFacingException(HttpStatus.BAD_GATEWAY, "호요버스 서버 응답 형식이 올바르지 않아요.");
            }
            String type = gachaType != null && banner.recordTypes().contains(gachaType) ? gachaType : banner.queryValue();
            return new GachaRecord(id, uid, type, gachaId, itemId, name, itemType, rank, time);
        }
    }

    /** 숫자 등급. 내보내기 도구에 따라 "5.0"처럼 쓰기도 해서 정수인 소수도 받는다. 숫자가 아니면 0 */
    static int parseRank(String rankType) {
        try {
            return Integer.parseInt(rankType.strip());
        } catch (RuntimeException e) {
            try {
                double value = Double.parseDouble(rankType.strip());
                return value == Math.rint(value) && value >= 0 && value <= 9 ? (int) value : 0;
            } catch (RuntimeException ignored) {
                return 0;
            }
        }
    }
}
