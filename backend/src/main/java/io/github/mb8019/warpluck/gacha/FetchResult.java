package io.github.mb8019.warpluck.gacha;

import java.util.List;

/**
 * 호요버스에서 받아 온 기록.
 *
 * @param truncated 배너당 최대 페이지 수에 걸려 더 오래된 기록을 다 읽지 못했는지 (그러면 첫 뽑기부터 있다고 볼 수 없다)
 */
public record FetchResult(List<GachaRecord> records, boolean truncated) {
}
