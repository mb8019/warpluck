package io.github.mb8019.warpluck.notify;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 새 리딤코드·쿠폰과 마감 임박 디스코드 알림.
 *
 * @param discordWebhookUrl 알림을 보낼 디스코드 채널의 웹후크 주소. 비우면 알림을 보내지 않는다 (비밀값: 로그에 남기지 않는다)
 * @param discordRoles      게임별로 부를 디스코드 역할 번호 (예: wuwa=123456789012345678,bluearchive=…). 없는 게임은 부르지 않는다
 * @param siteUrl           알림의 게임 이름에 걸 사이트 주소 (예: https://warpluck.example.com). 비우면 링크 없음
 * @param cron              확인하는 때 (초 분 시 일 월 요일). 기본은 오전 9시부터 밤 11시까지 30분마다(정각과 30분, 실제 확인은 5분 뒤). 잘못된 값이면 기본값을 쓴다
 * @param zone              cron의 시간대 (잘못된 값이면 한국 시간)
 * @param timeout           웹후크 요청 제한 시간
 */
@ConfigurationProperties("warpluck.notify")
public record CodeNotifyProperties(
        String discordWebhookUrl,
        String discordRoles,
        String siteUrl,
        String cron,
        String zone,
        Duration timeout) {

    boolean enabled() {
        return discordWebhookUrl != null && discordWebhookUrl.strip().matches("https?://\\S+");
    }
}
