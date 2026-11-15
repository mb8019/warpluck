package io.github.mb8019.warpluck.eternalreturn;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 이터널 리턴 쿠폰. 님블뉴런이 스팀에 올리는 공지의 한국어판에서 "쿠폰 번호/코드", "쿠폰 유효 기간", "쿠폰 리워드"를 읽는다.
 * (공식 사이트 새소식과 같은 글이 올라온다. 공식 사이트의 목록은 브라우저 스크립트로 불러와서 스팀 쪽이 받기 쉽다)
 *
 * @param enabled         끄면 받으러 가지 않고 "지금은 볼 수 없어요"로 답한다 (알림도 없다)
 * @param steamEventsUrl  스팀 이벤트 목록 주소 (ajaxgetpartnereventspageable, 키 필요 없음)
 * @param appId           스팀 앱 번호 (이터널 리턴 1049590)
 * @param events          한 번에 받는 공지 수 (쿠폰은 보통 1~4주 쓸 수 있어서 최근 것만 보면 된다)
 * @param refresh         목록을 다시 받는 간격 (그 사이에는 받아 둔 목록을 보여 준다)
 * @param retryAfter      받지 못했을 때 다시 해 보는 간격
 * @param undatedLifetime 기한을 못 읽은 쿠폰을 공지 뒤 이만큼만 보여 준다 (기한이 이미지에만 있는 공지)
 */
@ConfigurationProperties("warpluck.eternalreturn")
public record EternalReturnProperties(
        boolean enabled,
        String steamEventsUrl,
        int appId,
        int events,
        Duration refresh,
        Duration retryAfter,
        Duration undatedLifetime) {

    public EternalReturnProperties {
        events = Math.max(5, Math.min(events <= 0 ? 50 : events, 100));
        refresh = refresh == null ? Duration.ofMinutes(10) : refresh;
        retryAfter = retryAfter == null ? Duration.ofMinutes(5) : retryAfter;
        undatedLifetime = undatedLifetime == null ? Duration.ofDays(7) : undatedLifetime;
    }
}
