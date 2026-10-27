package io.github.mb8019.warpluck.ggst;

import java.time.Instant;
import java.util.List;

/**
 * 플레이어 한 명의 전적: 캐릭터별 랭크, 최근 몇 주 승률·상성, 최근 경기.
 *
 * @param platform   PC, PS, XB (모르면 null)
 * @param status     puddle.farm이 붙인 상태 (Public이 아니면 화면에 알린다. 모르면 null)
 * @param globalRank 전체 순위 (순위 밖이면 null)
 * @param tags       대회 입상 등 puddle.farm이 붙인 표시
 * @param weeks      승률·상성을 센 기간 (주)
 * @param wins       자세히 받은 캐릭터들의 승리 합
 * @param games      자세히 받은 캐릭터들의 경기 합
 * @param characters 레이팅 높은 순
 * @param checkedAt  puddle.farm에서 받은 시각
 */
public record GgstProfile(String id, String name, String platform, String status, Integer globalRank, List<String> tags,
        int weeks, int wins, int games, List<CharacterStats> characters, Instant checkedAt) {

    /**
     * @param legend        레전드(최상위) 표시가 붙었는지
     * @param characterRank 이 캐릭터 순위 (순위 밖이면 null)
     * @param detail        승률·상성·최근 경기. 레이팅 낮은 캐릭터는 받지 않아서 null
     * @param detailFailed  받으려 했지만 실패했는지
     */
    public record CharacterStats(String code, String name, GgstRank rank, boolean legend, Integer characterRank,
            Detail detail, boolean detailFailed) {
    }

    /**
     * @param wins     기간 안 승리
     * @param games    기간 안 경기
     * @param matchups 상대 캐릭터별 (경기 많은 순)
     * @param recent   최근 경기 (최신 순)
     */
    public record Detail(int wins, int games, List<Matchup> matchups, List<Match> recent) {
    }

    public record Matchup(String code, String name, int wins, int games) {
    }

    /**
     * @param at           경기 시각 (모르면 null)
     * @param opponentRank 그때 상대 랭크
     */
    public record Match(Instant at, boolean win, String opponentId, String opponentName, String opponentPlatform,
            String opponentCode, String opponentCharacter, GgstRank opponentRank, boolean opponentLegend) {
    }
}
