package io.github.mb8019.warpluck.gacha;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import io.github.mb8019.warpluck.config.UserFacingException;
import io.github.mb8019.warpluck.config.WarpLuckProperties;
import io.github.mb8019.warpluck.game.BannerType;
import io.github.mb8019.warpluck.game.Game;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 명조 튜닝 기록을 받는다. 공식 문서가 없어서 커뮤니티 도구들이 쓰는 형식을 따른다:
 * 배너 종류(cardPoolType)마다 POST 한 번으로 그 배너의 기록 전체(최신순, 약 6개월치)를 준다.
 *
 * <p>기록에 고유 번호가 없어서, 시각(초)·배너 종류·같은 초 안의 순서로 시간순으로 커지는 id를 만든다.
 * 10연차는 시각이 같으므로 순서까지 넣어야 저장한 기록과 겹치는지 정확히 알 수 있다.
 */
@Component
public class KuroGachaClient {

    private static final Logger log = LoggerFactory.getLogger(KuroGachaClient.class);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    /** 한 번에 받는 기록 개수(count)가 이상하게 크면 잘라서 센다 (10연차보다 많을 수 없다) */
    private static final int MAX_COUNT = 10;

    private final RestClient restClient;
    private final WarpLuckProperties.Kuro kuro;
    private final WarpLuckProperties.Hoyo limits;

    public KuroGachaClient(RestClient hoyoRestClient, WarpLuckProperties properties) {
        this.restClient = hoyoRestClient;
        this.kuro = properties.kuro();
        this.limits = properties.hoyo();
    }

    public KuroLink parseUrl(String raw) {
        return KuroLink.parse(raw);
    }

    /** 게임의 모든 배너를 차례로 받는다. 저장한 기록과는 id로 합치므로, 배너마다 한 번이면 끝이다 */
    public FetchResult fetchAll(Game game, KuroLink link, FetchProgress.Listener listener) {
        List<GachaRecord> records = new ArrayList<>();
        List<BannerType> banners = game.banners();
        int maxPerBanner = limits.maxPagesPerPool() * HoyoGachaClient.PAGE_SIZE;
        boolean truncated = false;
        int answered = 0;
        for (int i = 0; i < banners.size(); i++) {
            BannerType banner = banners.get(i);
            listener.onProgress(new FetchProgress(banner.label(), i + 1, banners.size(), 1, records.size()));
            if (i > 0) {
                pause(limits.pageDelay());
            }
            JsonNode response = query(link, banner);
            int code = response.path("code").asInt(-1);
            if (code != 0) {
                if (answered == 0) {
                    // 첫 배너부터 거절되면 링크가 만료됐거나 잘못된 것이다
                    log.info("kuro gacha query rejected with code {}", code);
                    throw new UserFacingException(HttpStatus.BAD_REQUEST,
                            "튜닝 기록 링크가 만료됐거나 올바르지 않아요. 게임에서 튜닝 기록을 다시 연 뒤 링크를 새로 뽑아 주세요.");
                }
                // 계정·서버에 없는 배너 종류는 거절될 수 있다. 받은 배너까지는 그대로 쓴다
                log.warn("kuro gacha query for {} rejected with code {}, skipped", banner.key(), code);
                continue;
            }
            answered++;
            List<JsonNode> items = new ArrayList<>();
            response.path("data").forEach(items::add);
            if (items.size() > maxPerBanner) {
                // 최신순이라 앞쪽(최근 기록)을 남긴다
                items = items.subList(0, maxPerBanner);
                truncated = true;
            }
            List<GachaRecord> converted = toRecords(link, banner, items);
            records.addAll(converted);
            log.info("fetched {} wuwa records for {}", converted.size(), banner.key());
        }
        return new FetchResult(records, truncated, false);
    }

    private JsonNode query(KuroLink link, BannerType banner) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("playerId", link.playerId());
        body.put("cardPoolId", link.cardPoolId());
        // 숫자로 보내야 한다 (문자열이면 거절된다)
        body.put("cardPoolType", Integer.parseInt(banner.queryValue()));
        body.put("serverId", link.serverId());
        body.put("languageCode", link.language());
        body.put("recordId", link.recordId());
        JsonNode response;
        try {
            response = restClient.post()
                    .uri(link.china() ? kuro.chinaApi() : kuro.globalApi())
                    .contentType(MediaType.APPLICATION_JSON)
                    // 바이트로 미리 바꿔 Content-Length를 붙인다 (객체를 넘기면 길이 없이 chunked로 가서 본문을 못 읽는 서버가 있다)
                    .body(JsonMapper.shared().writeValueAsBytes(body))
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientException e) {
            log.warn("kuro gacha query failed: {}", e.getClass().getSimpleName());
            throw new UserFacingException(HttpStatus.BAD_GATEWAY, "명조 기록 서버에 연결하지 못했어요. 잠시 후 다시 시도해 주세요.", e);
        }
        if (response == null || !response.isObject()) {
            throw new UserFacingException(HttpStatus.BAD_GATEWAY, "명조 기록 서버 응답이 비어 있어요.");
        }
        return response;
    }

    /**
     * 최신순 응답을 시간순 기록으로 바꾼다. id = 시각(초) × 10000 + 배너 종류 × 100 + 같은 초 안의 순서.
     * 같은 초의 기록은 응답 순서를 뒤집은 것이 뽑은 순서다.
     */
    static List<GachaRecord> toRecords(KuroLink link, BannerType banner, List<JsonNode> newestFirst) {
        int pool = Integer.parseInt(banner.queryValue());
        List<GachaRecord> out = new ArrayList<>();
        long lastSecond = Long.MIN_VALUE;
        int sequence = 0;
        for (int i = newestFirst.size() - 1; i >= 0; i--) {
            JsonNode item = newestFirst.get(i);
            String time = item.path("time").asString("");
            long second = secondOf(time);
            if (second != lastSecond) {
                lastSecond = second;
                sequence = 0;
            }
            int count = Math.clamp(item.path("count").asInt(1), 1, MAX_COUNT);
            for (int c = 0; c < count; c++) {
                if (sequence >= 100) {
                    throw unexpected();
                }
                String id = Long.toString(second * 10_000 + pool * 100L + sequence++);
                out.add(new GachaRecord(id, link.playerId(), banner.queryValue(), "",
                        item.path("resourceId").asString(""),
                        item.path("name").asString(""),
                        item.path("resourceType").asString(""),
                        item.path("qualityLevel").asInt(0),
                        time));
            }
        }
        return out;
    }

    private static long secondOf(String time) {
        try {
            long second = LocalDateTime.parse(time, TIME).toEpochSecond(ZoneOffset.UTC);
            // id 자릿수를 맞추려고 2001년 이후 기록만 받는다 (명조는 2024년 출시)
            if (second < 1_000_000_000L || second >= 10_000_000_000L) {
                throw unexpected();
            }
            return second;
        } catch (DateTimeParseException e) {
            throw unexpected();
        }
    }

    private static UserFacingException unexpected() {
        return new UserFacingException(HttpStatus.BAD_GATEWAY, "명조 기록 서버 응답 형식이 예상과 달라요. 잠시 후 다시 시도해 주세요.");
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
