package io.github.mb8019.warpluck.notify;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 새 유튜브 영상 디스코드 알림 (림버스 컴퍼니: 프로젝트문 공식 채널에서 제목에 Limbus·림버스가 들어간 영상).
 * 리딤코드 알림과 같은 웹후크(warpluck.notify.discord-webhook-url)로 보내고, 역할은 discord-roles의 limbus를 부른다.
 *
 * @param enabled   웹후크가 있어도 끄려면 false
 * @param channelId 유튜브 채널 번호 (UC로 시작하는 24자)
 * @param keywords  제목에 이 중 하나가 들어간 영상만 알린다 (쉼표로 나눔, 대소문자·띄어쓰기 무시). 비우면 모든 영상
 * @param cron      확인하는 때 (초 분 시 일 월 요일, warpluck.notify.zone 기준). 기본은 오전 9시부터 밤 11시까지 10분마다. 잘못된 값이면 기본값을 쓴다
 * @param feedUrl   유튜브 채널 새 영상 목록(RSS) 주소. 여기에 ?channel_id=를 붙인다
 * @param maxAge    올라온 지 이보다 오래된 영상은 알리지 않는다 (서버가 오래 꺼져 있다 켜졌을 때 지난 영상을 몰아 보내지 않게)
 * @param timeout   목록 요청 제한 시간
 */
@ConfigurationProperties("warpluck.notify.youtube")
public record YoutubeNotifyProperties(
        boolean enabled,
        String channelId,
        String keywords,
        String cron,
        String feedUrl,
        Duration maxAge,
        Duration timeout) {
}
