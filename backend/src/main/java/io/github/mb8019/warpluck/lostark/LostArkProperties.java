package io.github.mb8019.warpluck.lostark;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 로스트아크 소식. 공식 홈페이지의 이벤트·공지 목록(로그인·키 필요 없음)을 읽는다.
 *
 * @param enabled    끄면 받으러 가지 않고 "지금은 볼 수 없어요"로 답한다
 * @param siteUrl    공식 홈페이지 주소 (테스트는 흉내 서버)
 * @param refresh    이만큼 지나면 다시 받는다
 * @param checkEvery 받을 때가 됐는지 보는 간격 (받지 못했으면 이 간격으로 다시 해 본다)
 * @param timeout    요청 제한 시간
 */
@ConfigurationProperties("warpluck.lostark")
public record LostArkProperties(boolean enabled, String siteUrl, Duration refresh, Duration checkEvery, Duration timeout) {

    public LostArkProperties {
        siteUrl = siteUrl == null || siteUrl.isBlank() ? LostArkPages.SITE : siteUrl.strip().replaceAll("/+$", "");
        refresh = refresh == null ? Duration.ofMinutes(30) : refresh;
        checkEvery = checkEvery == null ? Duration.ofMinutes(5) : checkEvery;
        timeout = timeout == null ? Duration.ofSeconds(10) : timeout;
    }
}
