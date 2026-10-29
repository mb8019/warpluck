package io.github.mb8019.warpluck.limbus;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 림버스 컴퍼니 소식 화면. 프로젝트문이 스팀에 올리는 공지(제목·날짜)와 공식 유튜브 영상 설명(신규 인격 추출 날짜·이름)을 모은다.
 * 유튜브 채널과 제목 거르기는 warpluck.notify.youtube 설정을 같이 쓴다.
 *
 * @param enabled         끄면 "지금은 볼 수 없어요"로 답하고 받으러 가지 않는다
 * @param walpurgisAlerts 새 발푸르기스의 밤 공지를 디스코드(warpluck.notify의 웹후크)로 알릴지
 * @param steamNewsUrl  스팀 뉴스 API (GetNewsForApp, 키 필요 없음)
 * @param steamImageUrl 공지 글의 {STEAM_CLAN_IMAGE} 자리에 들어갈 이미지 주소
 * @param appId         스팀 앱 번호 (림버스 컴퍼니 1973530)
 * @param posts         한 번에 받는 공지 수 (발푸르기스의 밤은 석 달쯤마다라 지난 회차까지 보이게 넉넉히)
 * @param refresh       이만큼 지나면 다시 받는다
 * @param checkEvery    받을 때가 됐는지 보는 간격 (받지 못했으면 이 간격으로 다시 해 본다)
 * @param timeout       요청 제한 시간
 */
@ConfigurationProperties("warpluck.limbus")
public record LimbusProperties(
        boolean enabled,
        boolean walpurgisAlerts,
        String steamNewsUrl,
        String steamImageUrl,
        int appId,
        int posts,
        Duration refresh,
        Duration checkEvery,
        Duration timeout) {
}
