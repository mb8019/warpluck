package io.github.mb8019.warpluck.silverpalace;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import io.github.mb8019.warpluck.codes.RedeemCodes;

/**
 * 실버 팰리스 리딤코드. 설정에 넣어 둔 코드 가운데 기한이 남은 것을 준다 (바깥에 묻지 않는다).
 * 코드는 공식 사이트의 교환 코드 페이지에서 로그인한 뒤 넣는다: 그 주소를 교환 주소로 준다.
 * 다른 게임의 목록과 모양이 같아서 디스코드 알림·오늘 한눈에·새 소식 꼬리표가 그대로 쓴다.
 */
@Component
public class SilverPalaceCodeService {

    static final String SLUG = "silverpalace";
    private static final Logger log = LoggerFactory.getLogger(SilverPalaceCodeService.class);

    private final SilverPalaceProperties properties;
    private final Clock clock;
    /** 설정에서 읽은 코드 (켜질 때 한 번 읽는다. 기한은 줄 때마다 본다) */
    private final List<RedeemCodes.Code> configured;

    @Autowired
    public SilverPalaceCodeService(SilverPalaceProperties properties) {
        this(properties, Clock.systemUTC());
    }

    SilverPalaceCodeService(SilverPalaceProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
        this.configured = read(properties);
    }

    /** 지금 쓸 수 있는 코드. 꺼져 있으면 받은 적 없는 목록(checkedAt 없음)을 줘서 알림과 오늘 한눈에가 건너뛴다 */
    public RedeemCodes codes() {
        if (!properties.enabled()) {
            return new RedeemCodes(SLUG, true, List.of(), null, false);
        }
        Instant now = clock.instant();
        List<RedeemCodes.Code> live = configured.stream().filter(code -> now.isBefore(code.expiresAt())).toList();
        return new RedeemCodes(SLUG, true, live, now, false);
    }

    /** 다른 목록과 이름을 맞춘 것 (바깥에 묻지 않아서 기다릴 것이 없다) */
    public RedeemCodes codes(Duration maxAge) {
        return codes();
    }

    public RedeemCodes codesForPage() {
        return codes();
    }

    /**
     * 설정의 코드를 읽는다. 코드 모양이 아니거나 만료 시각이 없으면 쓰지 않는다 (지우는 것을 잊어도 영영 남지 않게).
     * 같은 코드가 두 번 있으면 먼저 것만 쓴다
     */
    private static List<RedeemCodes.Code> read(SilverPalaceProperties properties) {
        String redeemUrl = https(properties.redeemUrl());
        Map<String, RedeemCodes.Code> out = new LinkedHashMap<>();
        for (SilverPalaceProperties.Code item : properties.codes()) {
            String code = item.code() == null ? "" : item.code().strip().toUpperCase(Locale.ROOT);
            Instant expiresAt = null;
            try {
                expiresAt = item.expiresAt() == null ? null : OffsetDateTime.parse(item.expiresAt().strip()).toInstant();
            } catch (DateTimeParseException e) {
                // 아래에서 버린다
            }
            if (!code.matches("[A-Z0-9]{4,32}") || expiresAt == null) {
                log.warn("silverpalace code ignored: needs a code (A-Z, 0-9) and an expires-at time");
                continue;
            }
            List<String> rewards = new ArrayList<>();
            if (item.rewards() != null) {
                item.rewards().stream().filter(reward -> reward != null && !reward.isBlank()).map(String::strip).forEach(rewards::add);
            }
            out.putIfAbsent(code, new RedeemCodes.Code(code, List.copyOf(rewards), redeemUrl, expiresAt, https(item.noticeUrl())));
        }
        return List.copyOf(out.values());
    }

    /** https 주소만 쓴다 (그 밖의 것은 없는 것으로) */
    private static String https(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            URI uri = new URI(value.strip());
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null ? uri.toString() : null;
        } catch (URISyntaxException e) {
            return null;
        }
    }
}
