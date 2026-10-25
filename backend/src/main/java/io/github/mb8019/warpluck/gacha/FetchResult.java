package io.github.mb8019.warpluck.gacha;

import java.util.List;

/**
 * 호요버스에서 받아 온 기록.
 *
 * @param truncated 배너당 최대 페이지 수에 걸렸거나 페이지가 넘어가지 않아서 더 오래된 기록을 다 읽지 못했는지
 *                  (그러면 첫 뽑기부터 있다고 볼 수 없다)
 * @param reachedSaved 어떤 배너든 이미 저장한 기록에 닿아서 그보다 오래된 기록은 읽지 않았는지
 *                     (그 오래된 기록은 저장돼 있으므로, 받은 기록만으로는 전체가 아니다)
 */
public record FetchResult(List<GachaRecord> records, boolean truncated, boolean reachedSaved) {
}
