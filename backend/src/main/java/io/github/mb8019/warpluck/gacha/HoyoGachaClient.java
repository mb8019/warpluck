package io.github.mb8019.warpluck.gacha;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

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

    /** 이미 저장해 둔 기록인지. 닿으면 그 배너는 더 읽지 않는다 (그보다 오래된 기록은 저장돼 있다) */
    @FunctionalInterface
    public interface SavedRecords {
        SavedRecords NONE = record -> false;

        boolean contains(GachaRecord record);
    }

    /** 배너 하나를 어디까지 읽었는지 */
    enum Stop { END, TRUNCATED, SAVED }

    /** 게임의 모든 배너를 차례로 끝까지 읽는다 */
    public FetchResult fetchAll(Game game, GachaUrl url, FetchProgress.Listener listener) {
        return fetchAll(game, url, listener, SavedRecords.NONE);
    }

    /**
     * 게임의 모든 배너를 차례로 읽는다 (동시에 읽으면 retcode -110으로 차단되기 쉽다).
     * 이미 저장한 기록에 닿은 배너는 거기서 멈춰서, 저장한 계정은 새 기록이 있는 몇 페이지만 받는다.
     */
    public FetchResult fetchAll(Game game, GachaUrl url, FetchProgress.Listener listener, SavedRecords saved) {
        List<GachaRecord> records = new ArrayList<>();
        List<BannerType> banners = game.banners();
        boolean truncated = false;
        boolean reachedSaved = false;
        for (int i = 0; i < banners.size(); i++) {
            Stop stop = fetchBanner(game, url, banners.get(i), i + 1, records, listener, saved);
            truncated |= stop == Stop.TRUNCATED;
            reachedSaved |= stop == Stop.SAVED;
        }
        return new FetchResult(records, truncated, reachedSaved);
    }

    /** 한 배너를 최신 기록부터 end_id로 넘겨 가며 끝까지(또는 저장한 기록에 닿을 때까지) 읽는다 */
    Stop fetchBanner(Game game, GachaUrl url, BannerType banner, int bannerIndex, List<GachaRecord> out,
            FetchProgress.Listener listener, SavedRecords saved) {
        int before = out.size();
        Set<String> seen = new HashSet<>();
        String endId = "0";
        Stop stop = Stop.END;
        for (int page = 1; page <= properties.maxPagesPerPool(); page++) {
            listener.onProgress(new FetchProgress(banner.label(), bannerIndex, game.banners().size(), page, out.size()));
            pause(properties.pageDelay());
            List<HoyoResponse.Item> items = fetchPage(game, url.page(game.poolParam(), banner.queryValue(), PAGE_SIZE, endId));
            // 빈 페이지가 와야 끝이다. 요청한 개수보다 적게 와도 끝이라고 보지 않는다:
            // 서버가 한 페이지를 더 작게 줄 때가 있어서(젠레스에서 배너마다 5개만 받고 멈춘 일이 있었다) 다음 페이지를 한 번 더 묻는다
            if (items.isEmpty()) {
                break;
            }
            int added = 0;
            boolean reachedSaved = false;
            for (HoyoResponse.Item item : items) {
                GachaRecord record = item.toRecord(banner);
                // 저장된 기록과 겹치는 페이지까지는 받는다: 겹쳐야 그 사이에 빠진 기록이 없다고 확인된다
                reachedSaved |= saved.contains(record);
                if (seen.add(record.id())) {
                    out.add(record);
                    added++;
                }
            }
            if (reachedSaved) {
                stop = Stop.SAVED;
                break;
            }
            String lastId = items.getLast().id();
            if (added == 0 || !olderThan(lastId, endId)) {
                // 같은 페이지가 반복되거나 end_id가 무시되면 끝없이 같은 기록을 받게 되므로 여기서 멈춘다.
                // end_id보다 새 기록이 다시 왔으면 서버가 end_id를 무시한 것이라 더 오래된 기록이 남아 있을 수 있다:
                // 끝까지 받았다고 보면 "첫 뽑기부터 있음"으로 저장되고, 다음에 불러올 때 저장된 기록에서 멈춰서
                // 빠진 기록을 영영 채우지 못한다. end_id 기록 자체만 다시 왔으면(그 기록까지 포함해서 주는 서버) 끝이다
                String cursor = endId;
                if (items.stream().anyMatch(item -> newerThan(item.id(), cursor))) {
                    log.warn("{} {} paging did not advance at page {}", game.slug(), banner.key(), page);
                    stop = Stop.TRUNCATED;
                }
                break;
            }
            endId = lastId;
            if (page == properties.maxPagesPerPool()) {
                stop = Stop.TRUNCATED;
            }
        }
        log.info("fetched {} {} records for {}{}", out.size() - before, game.slug(), banner.key(),
                stop == Stop.END ? "" : " (" + stop.name().toLowerCase() + ")");
        return stop;
    }

    /** 기록 id는 시간순으로 커지는 숫자 문자열이다. endId "0"은 첫 페이지라는 뜻 */
    private static boolean olderThan(String id, String endId) {
        return "0".equals(endId) || compareIds(id, endId) < 0;
    }

    private static boolean newerThan(String id, String endId) {
        return !"0".equals(endId) && compareIds(id, endId) > 0;
    }

    private static int compareIds(String a, String b) {
        return a.length() != b.length() ? Integer.compare(a.length(), b.length()) : a.compareTo(b);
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
            default -> {
                // 서버가 준 메시지는 그대로 보여 주지 않고(중국어·HTML일 수 있음) 로그에만 남긴다. authkey는 들어 있지 않다
                String message = response.message() == null ? "" : response.message();
                log.warn("unexpected retcode {}: {}", response.retcode(), message.length() > 200 ? message.substring(0, 200) : message);
                yield new UserFacingException(HttpStatus.BAD_GATEWAY,
                        "호요버스 서버 오류 (retcode %d). 잠시 후 다시 시도해 주세요.".formatted(response.retcode()));
            }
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
