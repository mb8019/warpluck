package io.github.mb8019.warpluck.store;

import java.util.List;
import java.util.Set;

import io.github.mb8019.warpluck.gacha.GachaRecord;

/**
 * UID로 저장한 기록 전체.
 *
 * @param gapIds 바로 앞에 기록이 빠졌을 수 있는 기록의 id (게임 서버 보관 기간이 지나 못 받은 구간)
 */
public record StoredHistory(List<GachaRecord> records, Set<String> gapIds) {
}
