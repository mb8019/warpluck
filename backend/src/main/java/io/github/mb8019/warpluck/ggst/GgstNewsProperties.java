package io.github.mb8019.warpluck.ggst;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 길티기어 -Strive- 새소식 화면. 아크 시스템 웍스가 스팀에 올리는 공식 공지(패치 노트, 새 캐릭터, 이벤트, 점검)를 모은다.
 * 디스코드 알림은 없다.
 *
 * @param enabled       끄면 "지금은 볼 수 없어요"로 답하고 받으러 가지 않는다
 * @param steamNewsUrl  스팀 뉴스 API (GetNewsForApp, 키 필요 없음)
 * @param steamImageUrl 공지 글의 {STEAM_CLAN_IMAGE} 자리에 들어갈 이미지 주소
 * @param appId         스팀 앱 번호 (길티기어 -Strive- 1384160)
 * @param posts         한 번에 받는 공지 수
 * @param refresh       이만큼 지나면 다시 받는다
 * @param checkEvery    받을 때가 됐는지 보는 간격 (받지 못했으면 이 간격으로 다시 해 본다)
 * @param timeout       요청 제한 시간
 */
@ConfigurationProperties("warpluck.ggst-news")
public record GgstNewsProperties(
        boolean enabled,
        String steamNewsUrl,
        String steamImageUrl,
        int appId,
        int posts,
        Duration refresh,
        Duration checkEvery,
        Duration timeout) {

    public GgstNewsProperties {
        posts = Math.max(1, Math.min(posts, 100));
        refresh = refresh == null ? Duration.ofMinutes(30) : refresh;
        checkEvery = checkEvery == null ? Duration.ofMinutes(5) : checkEvery;
        timeout = timeout == null ? Duration.ofSeconds(10) : timeout;
    }
}
