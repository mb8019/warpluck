package io.github.mb8019.warpluck.analysis;

import java.util.Map;

/**
 * 한 달 동안의 뽑기 (기록 통계의 월별 표·그래프에 쓴다). 달은 기록에 적힌 시각(게임 서버 시각) 기준이다.
 * 가장 낮은 등급까지 모두 센다: 배너별 history에는 최고 등급과 그 아래 등급만 있어서 화면이 달마다 몇 번 뽑았는지 알 수 없다
 *
 * @param month       "2026-11"
 * @param pulls       그 달에 뽑은 횟수 (분석한 배너만)
 * @param topCount    그 달에 나온 최고 등급(5성 / S급) 수
 * @param secondCount 그 달에 나온 그 아래 등급(4성 / A급) 수
 * @param byBanner    배너 묶음 키 → 횟수 (뽑은 배너만)
 */
public record MonthStat(String month, int pulls, int topCount, int secondCount, Map<String, Integer> byBanner) {
}
