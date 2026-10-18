package io.github.mb8019.warpluck.gacha;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import io.github.mb8019.warpluck.config.UserFacingException;
import io.github.mb8019.warpluck.config.WarpLuckProperties;
import io.github.mb8019.warpluck.game.BannerType;
import io.github.mb8019.warpluck.game.Game;

/** 붙여넣은 URL로 호요버스 뽑기 기록 API를 페이지 끝까지 읽는다. authkey가 담긴 URL은 로그에 남기지 않는다. */
@Component
public class HoyoGachaClient {

    static final int PAGE_SIZE = 20;
    private static final int TOO_FREQUENT = -110;
    private static final int MAX_ATTEMPTS = 3;
    private static final Logger log = LoggerFactory.getLogger(HoyoGachaClient.class);

    private final RestClient restClient;
    private final WarpLuckProperties.Hoyo properties;

    public HoyoGachaClient(RestClient hoyoRestClient, WarpLuckProperties properties) {
        this.restClient = hoyoRestClient;
        this.properties = properties.hoyo();
    }

    public GachaUrl parseUrl(Game game, String raw) {
        return GachaUrl.parse(raw, game, properties.allowedHostSuffixes());
    }

    /** 게임의 모든 배너를 차례로 읽는다 (동시에 읽으면 retcode -110으로 차단되기 쉽다) */
    public List<GachaRecord> fetchAll(Game game, GachaUrl url, FetchProgress.Listener listener) {
        List<GachaRecord> records = new ArrayList<>();
        List<BannerType> banners = game.banners();
        for (int i = 0; i < banners.size(); i++) {
            fetchBanner(game, url, banners.get(i), i + 1, records, listener);
        }
        return records;
    }

    void fetchBanner(Game game, GachaUrl url, BannerType banner, int bannerIndex, List<GachaRecord> out,
            FetchProgress.Listener listener) {
        int before = out.size();
        String endId = "0";
        for (int page = 1; page <= properties.maxPagesPerPool(); page++) {
            listener.onProgress(new FetchProgress(banner.label(), bannerIndex, game.banners().size(), page, out.size()));
            pause(properties.pageDelay());
            List<HoyoResponse.Item> items = fetchPage(game, url.page(game.poolParam(), banner.queryValue(), page, PAGE_SIZE, endId));
            items.forEach(item -> out.add(item.toRecord(banner)));
            if (items.size() < PAGE_SIZE) {
                break;
            }
            endId = items.getLast().id();
        }
        log.info("fetched {} {} records for {}", out.size() - before, game.slug(), banner.key());
    }

    private List<HoyoResponse.Item> fetchPage(Game game, URI uri) {
        for (int attempt = 1; ; attempt++) {
            HoyoResponse response;
            try {
                response = restClient.get().uri(uri).retrieve().body(HoyoResponse.class);
            } catch (RestClientException e) {
                log.warn("gacha log request failed: {}", e.getClass().getSimpleName());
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
            throw errorOf(game, response);
        }
    }

    private static UserFacingException errorOf(Game game, HoyoResponse response) {
        return switch (response.retcode()) {
            case -101 -> new UserFacingException(HttpStatus.BAD_REQUEST,
                    "%s 기록 URL이 만료됐어요(약 24시간). 게임에서 %s 기록을 다시 열고 URL을 새로 뽑아 주세요."
                            .formatted(game.pullTerm(), game.pullTerm()));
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
