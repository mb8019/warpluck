package io.github.mb8019.warpluck.codes;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 리딤코드 목록. 호요버스·쿠로 게임즈 모두 공식 목록을 주지 않아서 커뮤니티 목록을 쓴다.
 *
 * @param enabled     끄면 목록을 받지 않고 "지금은 볼 수 없어요"로 답한다
 * @param hoyoCodesUrl hoyo-codes (실제 계정으로 입력해 보고 아직 쓸 수 있는 코드만 준다)
 * @param enneadUrl   hoyoverse-api (사용 가능·만료 코드와 보상을 준다)
 * @param wuwaCodesUrl 명조 코드 목록 JSON (wuwa-today: 두 곳 이상에서 확인한 코드만 사람이 올린다, 만료일 포함)
 * @param refresh     목록을 다시 받는 간격 (그 사이에는 받아 둔 목록을 보여 준다)
 * @param retryAfter  두 곳 모두 실패했을 때 다시 시도하기까지 기다리는 시간
 * @param timeout     요청 제한 시간
 */
@ConfigurationProperties("warpluck.codes")
public record RedeemCodeProperties(
        boolean enabled,
        String hoyoCodesUrl,
        String enneadUrl,
        String wuwaCodesUrl,
        Duration refresh,
        Duration retryAfter,
        Duration timeout) {
}
