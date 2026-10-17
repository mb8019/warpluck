package io.github.mb8019.warpluck.warp;

import java.util.ArrayList;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import io.github.mb8019.warpluck.config.UserFacingException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 다른 기록 사이트에서 내보낸 JSON을 읽는다.
 * UIGF v4(hkrpg[].list)와 SRGF(최상위 list) 모두 항목 필드가 API 응답과 같아서 list 배열만 찾으면 된다.
 */
@Component
public class WarpImportParser {

    private final ObjectMapper objectMapper;

    public WarpImportParser(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public List<WarpRecord> parse(byte[] json) {
        JsonNode root;
        try {
            root = objectMapper.readTree(json);
        } catch (JacksonException e) {
            throw invalid("JSON 파일을 읽지 못했어요.");
        }
        List<WarpRecord> records = new ArrayList<>();
        JsonNode accounts = root.path("hkrpg");
        if (accounts.isArray()) {
            for (JsonNode account : accounts) {
                readList(account.path("list"), account.path("uid").asString(null), records);
            }
        } else {
            readList(root.path("list"), root.path("info").path("uid").asString(null), records);
        }
        if (records.isEmpty()) {
            throw invalid("스타레일 워프 기록을 찾지 못했어요. UIGF v4 또는 SRGF 형식인지 확인해 주세요.");
        }
        return records;
    }

    private static void readList(JsonNode list, String accountUid, List<WarpRecord> out) {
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
            out.add(new WarpRecord(
                    id,
                    uid != null ? uid : accountUid,
                    gachaType,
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
