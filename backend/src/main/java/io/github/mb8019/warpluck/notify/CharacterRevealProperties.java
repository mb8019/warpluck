package io.github.mb8019.warpluck.notify;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 새 캐릭터 공개 디스코드 알림 (원신·스타레일·젠레스·명조·실버 팰리스). 리딤코드 알림과 같은 웹후크로 보내고, 게임마다 discord-roles의 역할을 부른다.
 *
 * @param enabled       웹후크가 있어도 끄려면 false
 * @param hoyolabUrl    HoYoLAB 공식 소식 API 주소 (원신·스타레일·젠레스, 키 필요 없음)
 * @param wuwaChannelId 명조 한국 공식 유튜브 채널 번호 (새 영상 목록 RSS로 받는다, 키 필요 없음). 비우면 명조는 보지 않는다
 * @param silverPalaceChannelId 실버 팰리스 공식 유튜브(영어) 채널 번호 (캐릭터 PV를 새 영상 목록 RSS로 받는다). 비우면 실버 팰리스는 보지 않는다
 * @param cron          확인하는 때 (초 분 시 일 월 요일, warpluck.notify.zone 기준). 기본은 오전 9시부터 밤 11시까지 10분마다(3분, 13분, …).
 *                      잘못된 값이면 기본값을 쓴다
 * @param maxAge        올라온 지 이보다 오래된 공개 글은 알리지 않고 기억만 한다 (처음 켤 때나 서버가 오래 꺼져 있다 켜졌을 때 지난 글을 몰아 보내지 않게)
 * @param timeout       HoYoLAB 요청 제한 시간
 */
@ConfigurationProperties("warpluck.character-reveals")
public record CharacterRevealProperties(
        boolean enabled,
        String hoyolabUrl,
        String wuwaChannelId,
        String silverPalaceChannelId,
        String cron,
        Duration maxAge,
        Duration timeout) {

    public CharacterRevealProperties {
        maxAge = maxAge == null || maxAge.isNegative() || maxAge.isZero() ? Duration.ofDays(2) : maxAge;
        timeout = timeout == null ? Duration.ofSeconds(10) : timeout;
    }
}
