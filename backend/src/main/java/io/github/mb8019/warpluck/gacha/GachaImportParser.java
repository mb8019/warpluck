package io.github.mb8019.warpluck.gacha;

import java.util.ArrayList;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import io.github.mb8019.warpluck.config.Josa;
import io.github.mb8019.warpluck.config.UserFacingException;
import io.github.mb8019.warpluck.game.Game;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 다른 기록 사이트에서 내보낸 JSON을 읽는다.
 * <ul>
 *   <li>UIGF v4: 게임별 배열(hk4e / hkrpg / nap) 안의 list</li>
 *   <li>UIGF v2·v3(원신), SRGF v1(스타레일): 최상위 list</li>
 * </ul>
 * 항목 필드는 모두 기록 API 응답과 같다.
 */
@Component
public class GachaImportParser {

    private final ObjectMapper objectMapper;

    public GachaImportParser(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public List<GachaRecord> parse(Game game, byte[] json) {
        JsonNode root;
        try {
            root = objectMapper.readTree(json);
        } catch (JacksonException e) {
            throw invalid("JSON 파일을 읽지 못했어요.");
        }
        List<GachaRecord> records = new ArrayList<>();
        JsonNode accounts = root.path(uigfKey(game));
        if (accounts.isArray()) {
            for (JsonNode account : accounts) {
                readList(game, account.path("list"), account.path("uid").asString(null), records);
            }
        } else if (root.path("list").isArray()) {
            checkLegacyGame(game, root.path("info"));
            readList(game, root.path("list"), root.path("info").path("uid").asString(null), records);
        }
        if (records.isEmpty()) {
            throw invalid("%s 기록을 찾지 못했어요. UIGF v4%s 형식인지, 고른 게임이 맞는지 확인해 주세요."
                    .formatted(game.label(), legacyFormatHint(game)));
        }
        return records;
    }

    private static String uigfKey(Game game) {
        return switch (game) {
            case GENSHIN -> "hk4e";
            case STAR_RAIL -> "hkrpg";
            case ZZZ -> "nap";
        };
    }

    private static String legacyFormatHint(Game game) {
        return switch (game) {
            case GENSHIN -> " 또는 UIGF v3";
            case STAR_RAIL -> " 또는 SRGF";
            case ZZZ -> "";
        };
    }

    /** 최상위 list 형식은 원신(UIGF v2·v3)과 스타레일(SRGF)이 같아서 info의 버전 필드로 구분한다 */
    private static void checkLegacyGame(Game game, JsonNode info) {
        Game fileGame = info.has("srgf_version") ? Game.STAR_RAIL : info.has("uigf_version") ? Game.GENSHIN : game;
        if (fileGame != game) {
            throw invalid("%s 기록 파일이에요. 위에서 %s 고른 뒤 다시 올려 주세요.".formatted(fileGame.label(), Josa.object(fileGame.label())));
        }
    }

    private static void readList(Game game, JsonNode list, String accountUid, List<GachaRecord> out) {
        if (!list.isArray()) {
            return;
        }
        for (JsonNode item : list) {
            String id = text(item, "id");
            String gachaType = text(item, "gacha_type");
            if (id == null || gachaType == null) {
                throw invalid("id 또는 gacha_type이 없는 기록이 있어요.");
            }
            String uid = text(item, "uid");
            out.add(new GachaRecord(
                    id,
                    uid != null ? uid : accountUid,
                    game.normalizeGachaType(gachaType),
                    text(item, "gacha_id"),
                    text(item, "item_id"),
                    text(item, "name"),
                    text(item, "item_type"),
                    HoyoResponse.parseRank(String.valueOf(text(item, "rank_type"))),
                    text(item, "time")));
        }
    }

    /** 내보내기 도구마다 숫자를 문자열 또는 숫자로 쓰므로 둘 다 받는다 */
    private static String text(JsonNode item, String field) {
        JsonNode node = item.get(field);
        if (node == null || node.isNull()) {
            return null;
        }
        return node.asString();
    }

    private static UserFacingException invalid(String message) {
        return new UserFacingException(HttpStatus.BAD_REQUEST, message);
    }
}
