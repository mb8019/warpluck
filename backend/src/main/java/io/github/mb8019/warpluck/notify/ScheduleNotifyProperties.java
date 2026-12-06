package io.github.mb8019.warpluck.notify;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 게임 일정 디스코드 알림 (웹후크·역할·확인하는 때는 warpluck.notify 것을 같이 쓴다).
 *
 * @param endgameAlerts 스타레일 고난이도 콘텐츠(혼돈의 기억·허구 이야기·종말의 환영·이상 중재)가 끝나기 하루 전에 알릴지
 * @param pickupAlerts  블루 아카이브 모집(한국 공지로 확정된 픽업)이 시작할 때와 끝나기 하루 전에 알릴지
 * @param raidAlerts    블루 아카이브 총력전·대결전(한국 공지로 확정된 것)이 시작할 때와 끝나기 하루 전에 알릴지
 */
@ConfigurationProperties("warpluck.notify.schedule")
public record ScheduleNotifyProperties(boolean endgameAlerts, boolean pickupAlerts, boolean raidAlerts) {

    boolean any() {
        return endgameAlerts || pickupAlerts || raidAlerts;
    }
}
