package io.github.mb8019.warpluck.profile;

import java.time.Duration;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import io.github.mb8019.warpluck.config.WarpLuckProperties;
import io.github.mb8019.warpluck.game.Game;
import tools.jackson.databind.JsonNode;

/**
 * UID로 공개 프로필(닉네임·레벨)을 읽는다. 뽑기 기록은 주지 않는다.
 * Enka 이용 규칙대로 직접 조회할 때만 부르고, 결과를 캐시하며, UID를 순회해서 모으지 않는다.
 * 실패해도 분석에는 영향이 없도록 빈 값을 돌려준다.
 */
@Component
public class EnkaClient {

    private static final Logger log = LoggerFactory.getLogger(EnkaClient.class);

    private final RestClient restClient;
    private final boolean enabled;
    private final Cache<String, Optional<PlayerProfile>> cache = Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofMinutes(10))
            .maximumSize(10_000)
            .build();

    public EnkaClient(RestClient enkaRestClient, WarpLuckProperties properties) {
        this.restClient = enkaRestClient;
        this.enabled = properties.enka().enabled();
    }

    public Optional<PlayerProfile> profile(Game game, String uid) {
        // Enka는 호요버스 게임만 지원한다 (명조 공개 프로필은 없다)
        if (!enabled || game.provider() != Game.Provider.HOYOVERSE) {
            return Optional.empty();
        }
        return cache.get(game.slug() + ":" + uid, key -> fetch(game, uid));
    }

    private Optional<PlayerProfile> fetch(Game game, String uid) {
        try {
            JsonNode body = restClient.get().uri(path(game), uid).retrieve().body(JsonNode.class);
            return body == null ? Optional.empty() : parse(game, body);
        } catch (RestClientException e) {
            // 404(없는 UID), 424(점검), 429(요청 과다) 등은 프로필 없이 진행한다
            log.info("enka profile unavailable for {}: {}", game.slug(), e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    private static String path(Game game) {
        return switch (game) {
            case GENSHIN -> "/api/uid/{uid}?info";
            case STAR_RAIL -> "/api/hsr/uid/{uid}";
            case ZZZ -> "/api/zzz/uid/{uid}";
            case WUTHERING_WAVES -> throw new IllegalArgumentException("Enka에는 명조 프로필이 없다");
        };
    }

    static Optional<PlayerProfile> parse(Game game, JsonNode body) {
        if (game.provider() != Game.Provider.HOYOVERSE) {
            return Optional.empty();
        }
        JsonNode node = switch (game) {
            case GENSHIN -> body.path("playerInfo");
            case STAR_RAIL -> body.path("detailInfo");
            case ZZZ -> body.path("PlayerInfo").path("SocialDetail").path("ProfileDetail");
            case WUTHERING_WAVES -> body.path("");
        };
        String nickname = switch (game) {
            case ZZZ -> node.path("Nickname").asString(null);
            default -> node.path("nickname").asString(null);
        };
        if (nickname == null || nickname.isBlank()) {
            return Optional.empty();
        }
        JsonNode level = game == Game.ZZZ ? node.path("Level") : node.path("level");
        String signature = switch (game) {
            case GENSHIN -> node.path("signature").asString(null);
            case STAR_RAIL -> node.path("signature").asString(null);
            case ZZZ -> body.path("PlayerInfo").path("SocialDetail").path("Desc").asString(null);
            case WUTHERING_WAVES -> null;
        };
        String levelLabel = switch (game) {
            case GENSHIN -> "모험 등급";
            case STAR_RAIL -> "개척 레벨";
            case ZZZ -> "인터노트 레벨";
            case WUTHERING_WAVES -> "유니온 레벨";
        };
        return Optional.of(new PlayerProfile(nickname, level.isNumber() ? level.asInt() : null, levelLabel,
                signature == null || signature.isBlank() ? null : signature));
    }
}
