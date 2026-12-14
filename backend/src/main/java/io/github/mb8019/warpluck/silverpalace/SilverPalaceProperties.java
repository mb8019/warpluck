package io.github.mb8019.warpluck.silverpalace;

import java.util.List;
import java.util.Objects;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 실버 팰리스 리딤코드. 공식 공지가 코드를 그림으로만 알려서(글로 읽을 곳이 없다) 공식 공지로 확인한 코드를 여기에 직접 넣는다.
 * 바깥에 묻지 않아서 받지 못하는 일이 없다.
 *
 * @param enabled   끄면 "지금은 볼 수 없어요"로 답한다 (알림과 오늘 한눈에에서도 빠진다)
 * @param redeemUrl 공식 사이트의 교환 코드 페이지 (로그인하고 코드를 직접 넣는다. 코드가 채워진 채로 열리지는 않는다)
 * @param codes     공식 공지로 확인한 코드
 */
@ConfigurationProperties("warpluck.silverpalace")
public record SilverPalaceProperties(boolean enabled, String redeemUrl, List<Code> codes) {

    public SilverPalaceProperties {
        codes = codes == null ? List.of() : codes.stream().filter(Objects::nonNull).toList();
    }

    /**
     * 직접 넣는 코드 하나
     *
     * @param code      코드 (영문 대문자·숫자)
     * @param rewards   보상
     * @param expiresAt 만료 시각 (시간대가 붙은 ISO 형식, 예: 2026-12-22T00:00:00+08:00). 꼭 넣는다: 지나면 저절로 빠진다
     * @param noticeUrl 코드를 알린 공식 공지 (없으면 비운다)
     */
    public record Code(String code, List<String> rewards, String expiresAt, String noticeUrl) {
    }
}
