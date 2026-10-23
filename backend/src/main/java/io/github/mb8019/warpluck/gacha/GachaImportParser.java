package io.github.mb8019.warpluck.gacha;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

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

    /**
     * 기록이 아주 많은 계정도 게임당 1만 개 안팎이라, 이보다 많으면 잘못된 파일이거나 서버를 느리게 하려는 요청으로 본다.
     * (운 계산은 기록 수의 제곱에 비례해서 커진다)
     */
    static final int MAX_RECORDS = 20_000;

    private final ObjectMapper objectMapper;

    public GachaImportParser(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public List<GachaRecord> parse(Game game, byte[] json) {
        // UIGF·SRGF는 호요버스 게임 형식이다. 명조 기록 파일은 도구마다 형식이 달라 아직 받지 않는다
        if (game.provider() != Game.Provider.HOYOVERSE) {
            throw invalid("%s 기록 파일은 아직 가져올 수 없어요. 튜닝 기록 링크로 불러와 주세요.".formatted(game.label()));
        }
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
                readList(game, account.path("list"), account.path("uid").asString(null), account.path("lang").asString(null), records);
            }
        } else if (root.path("list").isArray()) {
            JsonNode info = root.path("info");
            checkLegacyGame(game, info);
            readList(game, root.path("list"), info.path("uid").asString(null), info.path("lang").asString(null), records);
        }
        // 같은 기록이 두 번 들어 있으면(내보내기 도구가 겹쳐 쓴 경우 등) 천장 횟수가 틀어지므로 처음 것만 쓴다
        Map<String, GachaRecord> unique = new LinkedHashMap<>();
        for (GachaRecord record : records) {
            unique.putIfAbsent(record.id(), record);
        }
        // 분석할 수 있는 배너의 기록이 하나도 없으면 다른 게임 파일이거나 형식이 다른 것이다
        if (unique.values().stream().noneMatch(record -> game.bannerOf(record.gachaType()).isPresent())) {
            throw invalid("%s 기록을 찾지 못했어요. UIGF v4%s 형식인지, 고른 게임이 맞는지 확인해 주세요."
                    .formatted(game.label(), legacyFormatHint(game)));
        }
        List<GachaRecord> result = List.copyOf(unique.values());
        checkSingleAccount(game, result);
        return result;
    }

    /** 계정마다 천장이 따로라서, 여러 계정을 한 줄로 이어 분석하면 결과가 틀린다 */
    private static void checkSingleAccount(Game game, List<GachaRecord> records) {
        Set<String> uids = new LinkedHashSet<>();
        for (GachaRecord record : records) {
            if (record.uid() != null && !record.uid().isBlank()) {
                uids.add(record.uid().strip());
            }
        }
        if (uids.size() > 1) {
            throw invalid("파일에 %s 계정이 %d개 들어 있어요 (UID %s). 한 계정만 내보낸 파일을 올려 주세요."
                    .formatted(game.label(), uids.size(), String.join(", ", uids.stream().limit(5).map(GachaImportParser::shorten).toList())));
        }
    }

    private static String uigfKey(Game game) {
        return switch (game) {
            case GENSHIN -> "hk4e";
            case STAR_RAIL -> "hkrpg";
            case ZZZ -> "nap";
            case WUTHERING_WAVES -> throw new IllegalArgumentException("명조는 UIGF 형식이 없다");
        };
    }

    private static String legacyFormatHint(Game game) {
        return switch (game) {
            case GENSHIN -> " 또는 UIGF v3";
            case STAR_RAIL -> " 또는 SRGF";
            case ZZZ, WUTHERING_WAVES -> "";
        };
    }

    /** 최상위 list 형식은 원신(UIGF v2·v3)과 스타레일(SRGF)이 같아서 info의 버전 필드로 구분한다 */
    private static void checkLegacyGame(Game game, JsonNode info) {
        Game fileGame = info.has("srgf_version") ? Game.STAR_RAIL : info.has("uigf_version") ? Game.GENSHIN : game;
        if (fileGame != game) {
            throw invalid("%s 기록 파일이에요. 위에서 %s 고른 뒤 다시 올려 주세요.".formatted(fileGame.label(), Josa.object(fileGame.label())));
        }
    }

    private static void readList(Game game, JsonNode list, String accountUid, String accountLang, List<GachaRecord> out) {
        if (!list.isArray()) {
            return;
        }
        for (JsonNode item : list) {
            if (out.size() >= MAX_RECORDS) {
                throw invalid("기록이 너무 많아요. 한 파일에 %,d개까지 분석할 수 있어요.".formatted(MAX_RECORDS));
            }
            String id = text(item, "id");
            String gachaType = text(item, "gacha_type");
            if (id == null || gachaType == null) {
                throw invalid("id 또는 gacha_type이 없는 기록이 있어요.");
            }
            String itemId = text(item, "item_id");
            String lang = text(item, "lang");
            if (game == Game.GENSHIN && (itemId == null || itemId.isBlank())) {
                checkGenshinNameLanguage(lang != null ? lang : accountLang);
            }
            String uid = text(item, "uid");
            out.add(new GachaRecord(
                    id,
                    uid != null ? uid : accountUid,
                    game.normalizeGachaType(gachaType),
                    text(item, "gacha_id"),
                    itemId,
                    text(item, "name"),
                    text(item, "item_type"),
                    rankOf(item, id),
                    text(item, "time")));
        }
    }

    /** 등급이 없으면 최고 등급을 하나도 못 찾아서 "운이 최악"으로 잘못 나오므로 받지 않는다 */
    private static int rankOf(JsonNode item, String id) {
        String rank = text(item, "rank_type");
        int parsed = rank == null ? 0 : HoyoResponse.parseRank(rank);
        if (parsed <= 0) {
            throw invalid("등급(rank_type)이 없거나 잘못된 기록이 있어요 (id %s). 등급 정보까지 내보낸 파일을 올려 주세요.".formatted(shorten(id)));
        }
        return parsed;
    }

    /**
     * 원신 기록에 item_id가 없으면 이름으로 상시 5성을 찾는데, 이름은 한국어·영어만 알고 있다.
     * 다른 언어 이름이면 픽뚫을 픽업 승리로 잘못 세게 되므로 받지 않는다.
     */
    private static void checkGenshinNameLanguage(String lang) {
        if (lang == null || lang.isBlank()) {
            return;
        }
        String normalized = lang.strip().toLowerCase(Locale.ROOT);
        if (!normalized.startsWith("ko") && !normalized.startsWith("en")) {
            throw invalid("아이템 id가 없고 이름이 한국어·영어가 아닌(%s) 원신 기록이라 픽뚫을 판정할 수 없어요. 한국어나 영어로 내보낸 파일을 올려 주세요."
                    .formatted(shorten(lang.strip())));
        }
    }

    /** 파일 내용을 안내 문장에 넣을 때 너무 길지 않게 자른다 */
    private static String shorten(String value) {
        return value.length() <= 24 ? value : value.substring(0, 24) + "…";
    }

    /** 내보내기 도구마다 숫자를 문자열 또는 숫자로 쓰므로 둘 다 받는다. 객체나 배열이면 잘못된 파일이다 */
    private static String text(JsonNode item, String field) {
        JsonNode node = item.get(field);
        if (node == null || node.isNull()) {
            return null;
        }
        if (!node.isValueNode()) {
            throw invalid("기록의 %s 값이 올바르지 않아요.".formatted(field));
        }
        return node.asString();
    }

    private static UserFacingException invalid(String message) {
        return new UserFacingException(HttpStatus.BAD_REQUEST, message);
    }
}
