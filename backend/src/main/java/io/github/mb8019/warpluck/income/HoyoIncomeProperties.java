package io.github.mb8019.warpluck.income;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * HoYoLAB 공식 공지(버전 업데이트 안내·점검 예고)를 읽는 버전 재화 (원신·젠레스).
 *
 * @param genshinEnabled 끄면 원신 버전 재화는 "지금은 계산할 수 없어요"로 답하고 받으러 가지 않는다
 * @param zzzEnabled     끄면 젠레스 버전 재화도 그렇게 답한다
 * @param hoyolabUrl     HoYoLAB 공지 API 주소
 * @param notices        읽는 버전 업데이트 안내 수 (최근 것부터)
 * @param refresh        이만큼 지나면 다시 받는다
 * @param checkEvery     받을 때가 됐는지 보는 간격 (받지 못했으면 이 간격으로 다시 해 본다)
 * @param timeout        요청 제한 시간
 */
@ConfigurationProperties("warpluck.hoyo-income")
public record HoyoIncomeProperties(
        boolean genshinEnabled,
        boolean zzzEnabled,
        String hoyolabUrl,
        int notices,
        Duration refresh,
        Duration checkEvery,
        Duration timeout) {

    public HoyoIncomeProperties {
        notices = Math.max(2, Math.min(notices, 5));
        refresh = refresh == null ? Duration.ofHours(6) : refresh;
        checkEvery = checkEvery == null ? Duration.ofMinutes(10) : checkEvery;
        timeout = timeout == null ? Duration.ofSeconds(10) : timeout;
    }
}
