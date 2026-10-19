package io.github.mb8019.warpluck.store;

/**
 * @param addedRecords 이번에 새로 추가된 기록 수
 * @param fullHistory  저장된 기록이 계정의 첫 뽑기부터 있는지 (합친 뒤 기준)
 */
public record SaveResult(int addedRecords, boolean fullHistory) {
}
