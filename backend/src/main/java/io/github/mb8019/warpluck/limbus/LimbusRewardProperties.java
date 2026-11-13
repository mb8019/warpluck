package io.github.mb8019.warpluck.limbus;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 림버스 컴퍼니 우편 보상. 프로젝트문이 스팀에 올리는 공지의 한국어판에서 "보상 내역"과 우편 기한을 읽는다.
 * 요청은 림버스 소식 화면과 같은 스팀용 클라이언트(warpluck.limbus.timeout)로 보낸다.
 *
 * @param enabled         끄면 받으러 가지 않고 화면에는 "지금은 볼 수 없어요"로 답한다
 * @param alerts          새 보상과 마감 하루 전을 디스코드(warpluck.notify의 웹후크)로 알릴지
 * @param steamEventsUrl  스팀 이벤트 목록 (ajaxgetpartnereventspageable, 키 필요 없음, l=koreana로 한국어판을 받는다)
 * @param appId           스팀 앱 번호 (림버스 컴퍼니 1973530)
 * @param events          한 번에 받는 공지 수 (보상 우편은 일주일쯤 받을 수 있어서 최근 것만 보면 된다)
 * @param refresh         이만큼 지나면 다시 받는다
 * @param checkEvery      받을 때가 됐는지, 알릴 것이 있는지 보는 간격
 */
@ConfigurationProperties("warpluck.limbus-rewards")
public record LimbusRewardProperties(
        boolean enabled,
        boolean alerts,
        String steamEventsUrl,
        int appId,
        int events,
        Duration refresh,
        Duration checkEvery) {

    public LimbusRewardProperties {
        events = Math.max(5, Math.min(events <= 0 ? 30 : events, 100));
        refresh = refresh == null ? Duration.ofMinutes(30) : refresh;
        checkEvery = checkEvery == null ? Duration.ofMinutes(5) : checkEvery;
    }
}
