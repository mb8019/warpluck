package io.github.mb8019.warpluck.analysis;

import java.util.List;

/**
 * @param game        게임 slug (genshin / starrail / zzz)
 * @param uid         가린 UID (예: 80****123)
 * @param fullHistory true면 기록이 계정의 첫 뽑기부터 있다고 보고 첫 구간도 계산에 넣음
 * @param recordCount 분석한 기록 수 (지원하지 않는 배너 제외)
 * @param overall     운 계산 대상 배너를 모두 합친 결과 (계산할 기록이 없으면 null)
 * @param overallWithoutStandard 상시 배너(상시 기원·상시 워프·일반 채널)를 뺀 결과 (남는 배너에 계산할 기록이 없으면 null)
 * @param summary     AI 코멘트 요청에 그대로 넘기는 요약
 * @param months      달마다 뽑은 횟수 (오래된 달부터, 뽑은 달만)
 */
public record AnalysisReport(
        String game,
        String uid,
        boolean fullHistory,
        int recordCount,
        List<PoolReport> pools,
        LuckScore overall,
        LuckScore overallWithoutStandard,
        LuckSummary summary,
        List<MonthStat> months) {
}
