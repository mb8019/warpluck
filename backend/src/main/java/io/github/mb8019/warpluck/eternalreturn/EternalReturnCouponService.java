package io.github.mb8019.warpluck.eternalreturn;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.locks.ReentrantLock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import io.github.mb8019.warpluck.codes.RedeemCodeProperties;
import io.github.mb8019.warpluck.codes.RedeemCodes;
import io.github.mb8019.warpluck.config.BackgroundRefresh;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 이터널 리턴 쿠폰. 스팀 공지 한국어판 최근 events편을 refresh(기본 10분)마다 받아 본문의 쿠폰을 읽는다.
 * 같은 쿠폰이 여러 공지(새 쿠폰 안내, 기한 임박 안내)에 나오면 하나로 합친다. 기한이 지난 쿠폰은 다시 받기 전이라도 뺀다.
 * 화면(codesForPage)은 받아 둔 목록을 바로 주고 오래됐으면 뒤에서 다시 받는다. 디스코드 알림(codes(maxAge))은 받기가 끝날 때까지 기다린다.
 * 쿠폰은 게임 안 [옵션] → [서비스] → [쿠폰]에 입력해서, 교환 주소 대신 공지 주소를 준다.
 */
@Component
public class EternalReturnCouponService {

    static final String SLUG = "eternalreturn";
    private static final Logger log = LoggerFactory.getLogger(EternalReturnCouponService.class);

    private final RestClient restClient;
    private final EternalReturnProperties properties;
    private final Clock clock;
    private final ReentrantLock lock = new ReentrantLock();
    private final BackgroundRefresh refresher;
    private volatile List<RedeemCodes.Code> codes = List.of();
    private volatile Instant checkedAt;
    private volatile Instant failedAt;

    @Autowired
    public EternalReturnCouponService(RestClient steamRestClient, EternalReturnProperties properties) {
        this(steamRestClient, properties, Clock.systemUTC(), null);
    }

    /** background: 뒤에서 다시 받을 때 쓰는 실행기 (null이면 가상 스레드) */
    EternalReturnCouponService(RestClient restClient, EternalReturnProperties properties, Clock clock, Executor background) {
        this.restClient = restClient;
        this.properties = properties;
        this.clock = clock;
        this.refresher = background == null ? new BackgroundRefresh() : new BackgroundRefresh(background);
    }

    /** 서버가 켜지면 뒤에서 미리 받아 둔다 */
    @EventListener(ApplicationReadyEvent.class)
    void warmUp() {
        if (properties.enabled()) {
            refresher.start(this::codes);
        }
    }

    private boolean due(Instant now, Duration maxAge) {
        boolean fresh = checkedAt != null && failedAt == null && now.isBefore(checkedAt.plus(maxAge));
        boolean waiting = failedAt != null && now.isBefore(failedAt.plus(properties.retryAfter()));
        return properties.enabled() && !fresh && !waiting;
    }

    /** 오래됐으면(refresh 간격이 지났으면) 다시 받기가 끝날 때까지 기다린다 */
    public RedeemCodes codes() {
        return codes(properties.refresh());
    }

    /** 받은 지 maxAge가 지났으면 다시 받기가 끝날 때까지 기다린다 (디스코드 알림은 짧게 줘서 확인하는 때마다 새로 받는다) */
    public RedeemCodes codes(Duration maxAge) {
        lock.lock();
        try {
            Instant now = clock.instant();
            if (due(now, maxAge)) {
                refresh(now);
            }
            return snapshot(now);
        } finally {
            lock.unlock();
        }
    }

    /** 화면용: 받아 둔 목록을 바로 주고, 오래됐으면 뒤에서 다시 받는다. 아직 한 번도 받지 않았으면 기다린다 */
    public RedeemCodes codesForPage() {
        if (checkedAt == null && failedAt == null) {
            return codes();
        }
        if (due(clock.instant(), properties.refresh())) {
            refresher.start(this::codes);
        }
        return snapshot(clock.instant());
    }

    private RedeemCodes snapshot(Instant now) {
        Instant checked = checkedAt;
        List<RedeemCodes.Code> live = codes.stream().filter(code -> code.expiresAt() == null || now.isBefore(code.expiresAt())).toList();
        return new RedeemCodes(SLUG, true, live, checked, checked != null && failedAt != null);
    }

    private void refresh(Instant now) {
        List<EternalReturnNotices.Notice> notices = fetch();
        if (notices == null) {
            failedAt = now;
            log.info("eternal return coupons: steam notices unavailable");
            return;
        }
        codes = collect(notices, now);
        checkedAt = now;
        failedAt = null;
    }

    /**
     * 같은 쿠폰은 하나로: 보상·기한은 아는 쪽(기한은 나중 공지)을 쓰고, 주소는 처음 알린 공지를 쓴다.
     * 처음 알린 공지가 최근인 쿠폰이 위로 온다. 기한을 못 읽은 쿠폰은 공지 뒤 undatedLifetime 동안만 둔다
     */
    List<RedeemCodes.Code> collect(List<EternalReturnNotices.Notice> notices, Instant now) {
        List<EternalReturnNotices.Notice> ordered = notices.stream()
                // 올린 때를 모르거나 아직 올라오지 않은(예약) 공지는 뺀다
                .filter(notice -> notice.postedAt() != null && !notice.postedAt().isAfter(now.plus(Duration.ofHours(1))))
                .sorted(Comparator.comparing(EternalReturnNotices.Notice::postedAt))
                .toList();
        Map<String, RedeemCodes.Code> merged = new LinkedHashMap<>();
        Map<String, Instant> firstSeen = new HashMap<>();
        for (EternalReturnNotices.Notice notice : ordered) {
            for (EternalReturnCoupons.Coupon coupon : EternalReturnCoupons.parse(notice.lines(), notice.postedAt())) {
                firstSeen.putIfAbsent(coupon.code(), notice.postedAt());
                merged.merge(coupon.code(), new RedeemCodes.Code(coupon.code(), coupon.rewards(), null, coupon.expiresAt(), notice.url()),
                        (before, after) -> new RedeemCodes.Code(before.code(), before.rewards().isEmpty() ? after.rewards() : before.rewards(), null,
                                after.expiresAt() != null ? after.expiresAt() : before.expiresAt(), before.noticeUrl()));
            }
        }
        List<RedeemCodes.Code> fromNotices = merged.values().stream()
                .filter(code -> code.expiresAt() != null ? now.isBefore(code.expiresAt())
                        : now.isBefore(firstSeen.get(code.code()).plus(properties.undatedLifetime())))
                .sorted(Comparator.comparing((RedeemCodes.Code code) -> firstSeen.get(code.code())).reversed())
                .toList();
        // 직접 넣은 쿠폰은 공지에 아직 없는 것만 맨 위에 둔다 (공지에 올라오면 공지 것을 쓴다)
        List<RedeemCodes.Code> out = new ArrayList<>();
        for (RedeemCodes.Code extra : extraCodes()) {
            if (!merged.containsKey(extra.code()) && now.isBefore(extra.expiresAt())) {
                out.add(extra);
            }
        }
        out.addAll(fromNotices);
        return List.copyOf(out);
    }

    /** 설정에 직접 넣은 쿠폰. 코드 모양이 아니거나 만료 시각이 없으면 쓰지 않는다 (지우는 것을 잊어도 영영 남지 않게) */
    private List<RedeemCodes.Code> extraCodes() {
        List<RedeemCodes.Code> out = new ArrayList<>();
        for (RedeemCodeProperties.ExtraCode extra : properties.extra()) {
            String code = extra.code() == null ? "" : extra.code().strip().toUpperCase(Locale.ROOT);
            Instant expiresAt = null;
            try {
                expiresAt = extra.expiresAt() == null ? null : OffsetDateTime.parse(extra.expiresAt().strip()).toInstant();
            } catch (DateTimeParseException e) {
                // 아래에서 버린다
            }
            if (!code.matches("[A-Z0-9]{4,32}") || expiresAt == null) {
                log.warn("eternalreturn extra coupon ignored: needs a code (A-Z, 0-9) and an expires-at time");
                continue;
            }
            List<String> rewards = extra.rewards() == null ? List.of()
                    : extra.rewards().stream().filter(reward -> reward != null && !reward.isBlank()).map(String::strip).toList();
            out.add(new RedeemCodes.Code(code, rewards, null, expiresAt, null));
        }
        return out;
    }

    /** 최근 공지. 받지 못하면 null */
    private List<EternalReturnNotices.Notice> fetch() {
        try {
            URI uri = UriComponentsBuilder.fromUriString(properties.steamEventsUrl().strip())
                    .queryParam("clan_accountid", 0)
                    .queryParam("appid", properties.appId())
                    .queryParam("offset", 0)
                    .queryParam("count", properties.events())
                    .queryParam("l", "koreana")
                    .build()
                    .toUri();
            byte[] body = restClient.get().uri(uri).retrieve().body(byte[].class);
            if (body == null) {
                return null;
            }
            JsonNode response = JsonMapper.shared().readTree(body);
            if (!response.path("events").isArray()) {
                return null;
            }
            return EternalReturnNotices.parse(response, properties.appId());
        } catch (RestClientException | JacksonException | IllegalArgumentException | NullPointerException e) {
            log.debug("eternal return notices unavailable: {}", e.getClass().getSimpleName());
            return null;
        }
    }
}
