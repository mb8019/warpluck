package io.github.mb8019.warpluck.trickcal;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 트릭컬 리바이브 쿠폰. 공식 유튜브 채널(에피드게임즈)의 "게시물" 탭(키 필요 없음)에서 "쿠폰코드"가 적힌 글을 찾는다.
 * 유튜브 주소는 특별방송과 같은 것(warpluck.broadcasts.youtube-url)을 쓴다.
 *
 * @param enabled    끄면 받으러 가지 않고 "지금은 볼 수 없어요"로 답한다 (알림도 없다)
 * @param channelId  공식 유튜브 채널 번호
 * @param redeemUrl  공식 쿠폰 입력 페이지 (게시물에 적힌 주소. https가 아니라 게시물의 주소 그대로 쓴다)
 * @param refresh    이만큼 지나면 다시 받는다
 * @param checkEvery 받을 때가 됐는지 보는 간격
 */
@ConfigurationProperties("warpluck.trickcal")
public record TrickcalProperties(boolean enabled, String channelId, String redeemUrl, Duration refresh, Duration checkEvery) {

    public TrickcalProperties {
        redeemUrl = redeemUrl == null || redeemUrl.isBlank() ? null : redeemUrl.strip();
        refresh = refresh == null ? Duration.ofMinutes(30) : refresh;
        checkEvery = checkEvery == null ? Duration.ofMinutes(5) : checkEvery;
    }
}
