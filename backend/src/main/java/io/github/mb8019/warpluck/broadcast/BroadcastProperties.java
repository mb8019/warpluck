package io.github.mb8019.warpluck.broadcast;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 게임별 특별방송. 원신·스타레일·젠레스는 HoYoLAB 공식 소식(한국어), 블루 아카이브 한섭은 공식 커뮤니티(넥슨 포럼) 공지,
 * 블루 아카이브 일섭은 공식 사이트(bluearchive.jp) 공지의 페스·주년 방송만 읽는다.
 * 방송이 시작되면 디스코드(warpluck.notify의 웹후크)로 그 게임 역할을 불러 알린다.
 *
 * @param enabled      끄면 "지금은 볼 수 없어요"로 답하고 받으러 가지 않는다 (알림도 없다)
 * @param alerts       방송이 시작될 때 디스코드로 알릴지
 * @param hoyolabUrl   HoYoLAB 소식 API 주소
 * @param forumUrl     블루 아카이브 공식 커뮤니티(넥슨 포럼) 주소
 * @param forumBoards  방송 공지를 찾는 게시판 (진행 이벤트, 공지사항, 끝난 공지를 옮겨 두는 종료 이벤트)
 * @param yostarUrl    블루 아카이브 일섭 공식 사이트의 공지 API 주소 (비우면 일섭은 받지 않는다)
 * @param eternalReturnUrl 이터널 리턴 스팀 공지(한국어판) 목록 주소 (비우면 이터널 리턴은 공식 유튜브만 본다)
 * @param youtubeChannels 출처(genshin, starrail, zzz, wuwa, bluearchive-kr, bluearchive-jp) → 공식 유튜브 채널 (UC…). 방송 라이브를 미리 예약해 둔다.
 *                     명조는 이것이 유일한 출처라 비우면 명조는 받지 않는다
 * @param youtubeUrl  유튜브 주소. 영상 페이지(/watch?v=…)에서 방송 시작 시각을, RSS가 안 될 때는 채널 라이브 탭(/channel/UC…/streams)에서 방송을 읽는다.
 *                     비우면 유튜브는 보지 않는다
 * @param hoyolabPages 게임마다 받는 HoYoLAB 소식 쪽수 (한 쪽에 50개. 지난 방송도 몇 개 보이게)
 * @param refresh      공지를 다시 받는 간격 (방송이 한 시간 안으로 다가오면 retryAfter 간격으로 받는다: 연기 공지를 놓치지 않게)
 * @param checkEvery   방송이 시작됐는지 보는 간격 (받아 둔 것으로 본다)
 * @param retryAfter   받지 못했을 때 다시 해 보는 간격
 * @param alertWindow  시작하고 이 시간 안에만 알린다 (서버가 오래 꺼져 있다 켜졌을 때 끝난 방송을 알리지 않게)
 * @param timeout      요청 제한 시간
 */
@ConfigurationProperties("warpluck.broadcasts")
public record BroadcastProperties(
        boolean enabled,
        boolean alerts,
        String hoyolabUrl,
        String forumUrl,
        List<String> forumBoards,
        String yostarUrl,
        String eternalReturnUrl,
        Map<String, String> youtubeChannels,
        String youtubeUrl,
        int hoyolabPages,
        Duration refresh,
        Duration checkEvery,
        Duration retryAfter,
        Duration alertWindow,
        Duration timeout) {

    public BroadcastProperties {
        forumBoards = forumBoards == null ? List.of() : List.copyOf(forumBoards);
        youtubeChannels = youtubeChannels == null ? Map.of() : Map.copyOf(youtubeChannels);
        hoyolabPages = Math.max(1, Math.min(hoyolabPages, 4));
        refresh = refresh == null ? Duration.ofMinutes(30) : refresh;
        checkEvery = checkEvery == null ? Duration.ofMinutes(1) : checkEvery;
        retryAfter = retryAfter == null ? Duration.ofMinutes(5) : retryAfter;
        alertWindow = alertWindow == null ? Duration.ofMinutes(30) : alertWindow;
        timeout = timeout == null ? Duration.ofSeconds(10) : timeout;
    }
}
