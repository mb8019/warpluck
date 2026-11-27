package io.github.mb8019.warpluck.notify;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 받아 두는 목록(리딤코드·특별방송·미래시 등)을 오래 받지 못할 때의 디스코드 알림.
 *
 * @param enabled    끄면 알리지 않는다 (상태는 계속 보고 /api/status로 준다)
 * @param webhookUrl 이 알림만 보낼 다른 채널의 웹후크 주소 (관리자 채널). 비우면 warpluck.notify의 웹후크로 보낸다 (비밀값: 로그에 남기지 않는다)
 * @param after      이만큼 넘게 못 받으면 알린다
 * @param checkEvery 목록들을 보는 간격
 */
@ConfigurationProperties("warpluck.notify.feeds")
public record FeedAlertProperties(boolean enabled, String webhookUrl, Duration after, Duration checkEvery) {

    public FeedAlertProperties {
        after = after == null || after.isNegative() || after.isZero() ? Duration.ofHours(12) : after;
        checkEvery = checkEvery == null || checkEvery.compareTo(Duration.ofMinutes(1)) < 0 ? Duration.ofMinutes(10) : checkEvery;
    }

    /** 따로 정한 웹후크 (없으면 null) */
    String ownWebhook() {
        return webhookUrl != null && webhookUrl.strip().matches("https?://\\S+") ? webhookUrl.strip() : null;
    }
}
