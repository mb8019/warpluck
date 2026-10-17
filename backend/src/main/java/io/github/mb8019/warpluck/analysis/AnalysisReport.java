package io.github.mb8019.warpluck.analysis;

import java.util.List;

/**
 * @param uid         가린 UID (예: 80****123)
 * @param fullHistory true면 기록이 계정의 첫 워프부터 있다고 보고 첫 구간도 계산에 넣음
 * @param overall     운 계산 대상 배너를 모두 합친 결과 (계산할 5성이 없으면 null)
 * @param summary     AI 코멘트 요청에 그대로 넘기는 요약
 */
public record AnalysisReport(
        String uid,
        boolean fullHistory,
        List<PoolReport> pools,
        LuckScore overall,
        LuckSummary summary) {
}
