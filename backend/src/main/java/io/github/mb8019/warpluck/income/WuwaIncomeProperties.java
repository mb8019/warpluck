package io.github.mb8019.warpluck.income;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 명조 버전 재화가 읽는 공식 사이트 공지 (버전 업데이트 내용 안내).
 *
 * @param enabled    끄면 "지금은 계산할 수 없어요"로 답하고 받으러 가지 않는다
 * @param noticeUrl  공식 사이트 공지 자료의 주소 (한국어. 뒤에 /ArticleMenu.json, /article/번호.json이 붙는다)
 * @param notices    읽는 버전 업데이트 내용 안내 수 (최근 것부터)
 * @param refresh    이만큼 지나면 다시 받는다
 * @param checkEvery 받을 때가 됐는지 보는 간격 (받지 못했으면 이 간격으로 다시 해 본다)
 * @param timeout    요청 제한 시간
 */
@ConfigurationProperties("warpluck.wuwa-income")
public record WuwaIncomeProperties(
        boolean enabled,
        String noticeUrl,
        int notices,
        Duration refresh,
        Duration checkEvery,
        Duration timeout) {

    public WuwaIncomeProperties {
        notices = Math.max(2, Math.min(notices, 5));
        refresh = refresh == null ? Duration.ofHours(6) : refresh;
        checkEvery = checkEvery == null ? Duration.ofMinutes(10) : checkEvery;
        timeout = timeout == null ? Duration.ofSeconds(10) : timeout;
    }
}
