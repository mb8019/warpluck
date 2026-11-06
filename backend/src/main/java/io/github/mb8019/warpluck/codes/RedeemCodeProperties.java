package io.github.mb8019.warpluck.codes;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 리딤코드 목록. 호요버스·쿠로 게임즈 모두 공식 목록을 주지 않아서 커뮤니티 목록을 쓴다.
 *
 * @param enabled      끄면 목록을 받지 않고 "지금은 볼 수 없어요"로 답한다
 * @param hoyoCodesUrl hoyo-codes (실제 계정으로 입력해 보고 아직 쓸 수 있는 코드만 준다)
 * @param enneadUrl    hoyoverse-api (사용 가능·만료 코드와 보상을 준다)
 * @param wuwaCodesUrl 명조 코드 목록 JSON (wuwa-today: 두 곳 이상에서 확인한 코드만 사람이 올린다, 만료일 포함)
 * @param wuwaWikiUrl  명조 팬 위키(Fandom) 주소. Redemption Code 문서의 사용 가능 표를 읽는다 (wuwa-today보다 빨리 올라온다). 비우면 쓰지 않는다
 * @param wuwaExtra    두 목록에 아직 없는 명조 코드를 직접 넣는 곳 (방송 코드처럼 짧게 쓰는 코드를 바로 알리려고). 만료 시각이 지나면 저절로 빠진다
 * @param refresh      목록을 다시 받는 간격 (그 사이에는 받아 둔 목록을 보여 준다)
 * @param retryAfter   두 곳 모두 실패했을 때 다시 시도하기까지 기다리는 시간
 * @param timeout      요청 제한 시간
 */
@ConfigurationProperties("warpluck.codes")
public record RedeemCodeProperties(
        boolean enabled,
        String hoyoCodesUrl,
        String enneadUrl,
        String wuwaCodesUrl,
        String wuwaWikiUrl,
        List<ExtraCode> wuwaExtra,
        Duration refresh,
        Duration retryAfter,
        Duration timeout) {

    public RedeemCodeProperties {
        wuwaExtra = wuwaExtra == null ? List.of() : wuwaExtra.stream().filter(Objects::nonNull).toList();
    }

    /**
     * 직접 넣는 코드 하나
     *
     * @param code      코드 (영문 대문자·숫자)
     * @param rewards   보상 ("100 Astrite"처럼 영어로 넣으면 아는 이름은 한국어로 바꾼다)
     * @param expiresAt 만료 시각 (ISO-8601, 예: 2026-11-08T08:00-08:00). 반드시 넣는다: 없으면 그 코드는 쓰지 않는다
     */
    public record ExtraCode(String code, List<String> rewards, String expiresAt) {
    }
}
