package io.github.mb8019.warpluck.warp;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import io.github.mb8019.warpluck.config.UserFacingException;
import io.github.mb8019.warpluck.config.WarpLuckProperties;

/** 붙여넣은 URL로 호요버스 워프 기록 API를 페이지 끝까지 읽는다. authkey가 담긴 URL은 로그에 남기지 않는다. */
@Component
public class HoyoWarpClient {

    static final int PAGE_SIZE = 20;
    private static final int TOO_FREQUENT = -110;
    private static final int MAX_ATTEMPTS = 3;
    private static final Logger log = LoggerFactory.getLogger(HoyoWarpClient.class);

    private final RestClient restClient;
    private final WarpLuckProperties.Hoyo properties;

    public HoyoWarpClient(RestClient hoyoRestClient, WarpLuckProperties properties) {
        this.restClient = hoyoRestClient;
        this.properties = properties.hoyo();
    }

    public WarpUrl parseUrl(String raw) {
        return WarpUrl.parse(raw, properties.allowedHostSuffixes());
    }

    public Map<GachaPool, List<WarpRecord>> fetchAll(WarpUrl url) {
        Map<GachaPool, List<WarpRecord>> byPool = new EnumMap<>(GachaPool.class);
        for (GachaPool pool : GachaPool.values()) {
            byPool.put(pool, fetchPool(url, pool));
        }
        return byPool;
    }

    List<WarpRecord> fetchPool(WarpUrl url, GachaPool pool) {
        List<WarpRecord> records = new ArrayList<>();
        String endId = "0";
        for (int page = 1; page <= properties.maxPagesPerPool(); page++) {
            pause(properties.pageDelay());
            List<HoyoResponse.Item> items = fetchPage(url.page(pool.gachaType(), page, PAGE_SIZE, endId));
            items.forEach(item -> records.add(item.toRecord()));
            if (items.size() < PAGE_SIZE) {
                break;
            }
            endId = items.getLast().id();
        }
        log.info("fetched {} records for {}", records.size(), pool);
        return records;
    }

    private List<HoyoResponse.Item> fetchPage(URI uri) {
        for (int attempt = 1; ; attempt++) {
            HoyoResponse response;
            try {
                response = restClient.get().uri(uri).retrieve().body(HoyoResponse.class);
            } catch (RestClientException e) {
                log.warn("warp log request failed: {}", e.getClass().getSimpleName());
                throw new UserFacingException(HttpStatus.BAD_GATEWAY, "호요버스 서버에 연결하지 못했어요. 잠시 후 다시 시도해 주세요.", e);
            }
            if (response == null) {
                throw new UserFacingException(HttpStatus.BAD_GATEWAY, "호요버스 서버 응답이 비어 있어요.");
            }
            if (response.retcode() == 0) {
                return response.data() == null || response.data().list() == null ? List.of() : response.data().list();
            }
            if (response.retcode() == TOO_FREQUENT && attempt < MAX_ATTEMPTS) {
                pause(properties.pageDelay().multipliedBy(5L * attempt));
                continue;
            }
            throw errorOf(response);
        }
    }

    private static UserFacingException errorOf(HoyoResponse response) {
        return switch (response.retcode()) {
            case -101 -> new UserFacingException(HttpStatus.BAD_REQUEST,
                    "워프 기록 URL이 만료됐어요(약 24시간). 게임에서 워프 기록을 다시 열고 URL을 새로 뽑아 주세요.");
            case -100 -> new UserFacingException(HttpStatus.BAD_REQUEST,
                    "URL의 인증 정보가 올바르지 않아요. 복사 중에 잘리지 않았는지 확인해 주세요.");
            case TOO_FREQUENT -> new UserFacingException(HttpStatus.TOO_MANY_REQUESTS,
                    "호요버스 서버가 요청이 너무 잦다고 해요. 잠시 후 다시 시도해 주세요.");
            default -> new UserFacingException(HttpStatus.BAD_GATEWAY,
                    "호요버스 서버 오류 (retcode %d): %s".formatted(response.retcode(), response.message()));
        };
    }

    private static void pause(Duration duration) {
        if (duration.isZero() || duration.isNegative()) {
            return;
        }
        try {
            Thread.sleep(duration);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new UserFacingException(HttpStatus.SERVICE_UNAVAILABLE, "요청이 중단됐어요.");
        }
    }
}
