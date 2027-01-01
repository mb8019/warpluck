package io.github.mb8019.warpluck.silverpalace;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 실버 팰리스 보상 소식. 공식 유튜브 채널의 "게시물" 탭(키 필요 없음)에서 보상·이벤트·코드가 적힌 글을 찾는다.
 * 유튜브 주소와 채널은 특별방송과 같은 것(warpluck.broadcasts)을 쓴다.
 *
 * @param enabled    끄면 받으러 가지 않고 화면에는 "지금은 볼 수 없어요"로 답한다
 * @param alerts     새 보상 글과 마감 하루 전을 디스코드(warpluck.notify의 웹후크)로 알릴지
 * @param refresh    이만큼 지나면 다시 받는다
 * @param checkEvery 받을 때가 됐는지, 알릴 것이 있는지 보는 간격
 */
@ConfigurationProperties("warpluck.silverpalace-rewards")
public record SilverPalaceRewardProperties(boolean enabled, boolean alerts, Duration refresh, Duration checkEvery) {

    public SilverPalaceRewardProperties {
        refresh = refresh == null ? Duration.ofMinutes(30) : refresh;
        checkEvery = checkEvery == null ? Duration.ofMinutes(5) : checkEvery;
    }
}
