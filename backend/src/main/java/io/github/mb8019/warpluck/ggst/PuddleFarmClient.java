package io.github.mb8019.warpluck.ggst;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import io.github.mb8019.warpluck.config.FixedWindowRateLimiter;
import io.github.mb8019.warpluck.config.UserFacingException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * puddle.farm API (https://puddle.farm/ggst/api). 공개 API지만 개인이 운영하는 곳이라, 서버 전체 요청 수를 분당 상한 안으로 묶는다.
 * 찾는 대상이 없으면 null, 그 밖의 실패는 사용자에게 보여 줄 수 있는 503으로 바꾼다 (로그에는 오류 종류만 남긴다).
 */
@Component
public class PuddleFarmClient {

    private static final Logger log = LoggerFactory.getLogger(PuddleFarmClient.class);
    static final String UNAVAILABLE = "지금은 puddle.farm에서 길티기어 전적을 받지 못했어요. 잠시 후 다시 시도해 주세요.";
    static final String BUSY = "전적 요청이 많아서 잠시 쉬고 있어요. 1분 뒤에 다시 시도해 주세요.";

    private final RestClient restClient;
    private final FixedWindowRateLimiter upstream;

    public PuddleFarmClient(@Qualifier("ggstRestClient") RestClient restClient, GgstProperties properties) {
        this.restClient = restClient;
        this.upstream = new FixedWindowRateLimiter(properties.upstreamPerMinute());
    }

    /** 플레이어 이름 검색 (부분 일치, 많아야 100줄) */
    JsonNode search(String query) {
        return get("/player/search?search_string={query}&exact=false", query);
    }

    /** 캐릭터별 레이팅이 든 플레이어 정보. 없는 플레이어면 null */
    JsonNode player(String id) {
        return get("/player/{id}", id);
    }

    /** 한 캐릭터의 최근 경기 (최신 순) */
    JsonNode history(String id, String code, int count) {
        return get("/player/{id}/{code}/history?count={count}&offset=0", id, code, count);
    }

    /** 한 캐릭터의 상대 캐릭터별 승패. 기간 단위는 주 */
    JsonNode matchups(String id, String code, int weeks) {
        return get("/matchups/{id}/{code}/{weeks}", id, code, weeks);
    }

    private JsonNode get(String uri, Object... variables) {
        if (!upstream.tryAcquire("puddle.farm")) {
            throw new UserFacingException(HttpStatus.SERVICE_UNAVAILABLE, BUSY);
        }
        try {
            byte[] body = restClient.get().uri(uri, variables).retrieve().body(byte[].class);
            if (body == null) {
                throw new IllegalArgumentException("empty body");
            }
            return JsonMapper.shared().readTree(body);
        } catch (HttpClientErrorException.NotFound e) {
            return null;
        } catch (RestClientException | JacksonException | IllegalArgumentException e) {
            log.info("puddle.farm unavailable: {}", e.getClass().getSimpleName());
            throw new UserFacingException(HttpStatus.SERVICE_UNAVAILABLE, UNAVAILABLE, e);
        }
    }
}
