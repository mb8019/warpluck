package io.github.mb8019.warpluck.ggst;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 길티기어 -Strive- 전적. puddle.farm(커뮤니티 프로젝트)이 랭크 매치 리플레이로 모은 레이팅·전적을 받아 온다.
 *
 * @param enabled         끄면 "지금은 볼 수 없어요"로 답한다
 * @param apiUrl          puddle.farm API 주소 (리다이렉트를 따라가지 않으므로 최종 주소를 쓴다)
 * @param cacheFor        같은 검색어·플레이어를 다시 받지 않고 보여 주는 시간
 * @param matchupWeeks    승률·상성을 셀 기간 (주)
 * @param recentMatches   캐릭터마다 보여 줄 최근 경기 수
 * @param detailCharacters 승률·상성·최근 경기까지 받는 캐릭터 수 (레이팅 높은 순). 나머지는 티어만 보여 준다
 * @param upstreamPerMinute puddle.farm에 보내는 요청의 분당 상한 (서버 전체)
 * @param timeout         요청 제한 시간
 */
@ConfigurationProperties("warpluck.ggst")
public record GgstProperties(
        boolean enabled,
        String apiUrl,
        Duration cacheFor,
        int matchupWeeks,
        int recentMatches,
        int detailCharacters,
        int upstreamPerMinute,
        Duration timeout) {
}
