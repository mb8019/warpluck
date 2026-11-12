package io.github.mb8019.warpluck.endgame;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 고난이도 콘텐츠 일정 (일퀘 체크가 쓴다). 스타레일은 HoYoLAB 공식 공지의 버전 업데이트 안내에서
 * 혼돈의 기억·허구 이야기·종말의 환영 기간을 읽는다.
 *
 * @param enabled    끄면 "지금은 볼 수 없어요"로 답하고 받으러 가지 않는다 (일퀘 체크는 2주 기준일로 계산한다)
 * @param hoyolabUrl HoYoLAB 공지 API 주소
 * @param notices    읽는 버전 업데이트 안내 수 (최근 것부터). 지금 열린 기수가 지난 버전 공지에만 있어서 둘 이상이어야 한다
 * @param refresh    이만큼 지나면 다시 받는다
 * @param checkEvery 받을 때가 됐는지 보는 간격 (받지 못했으면 이 간격으로 다시 해 본다)
 * @param timeout    요청 제한 시간
 */
@ConfigurationProperties("warpluck.endgame")
public record EndgameProperties(
        boolean enabled,
        String hoyolabUrl,
        int notices,
        Duration refresh,
        Duration checkEvery,
        Duration timeout) {

    public EndgameProperties {
        notices = Math.max(2, Math.min(notices, 5));
        refresh = refresh == null ? Duration.ofHours(6) : refresh;
        checkEvery = checkEvery == null ? Duration.ofMinutes(10) : checkEvery;
        timeout = timeout == null ? Duration.ofSeconds(10) : timeout;
    }
}
