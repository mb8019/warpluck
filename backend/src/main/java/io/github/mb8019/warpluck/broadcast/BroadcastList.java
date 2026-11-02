package io.github.mb8019.warpluck.broadcast;

import java.time.Instant;
import java.util.List;

/**
 * 한 게임의 특별방송 (최근 것부터).
 *
 * @param game       게임
 * @param broadcasts 다가오는 방송과 지난 방송
 * @param checkedAt  마지막으로 공지를 받은 때 (아직 못 받았으면 null)
 * @param stale      최근 확인에 실패해서 예전에 받은 것을 보여 주는 중인지
 */
public record BroadcastList(String game, List<Broadcast> broadcasts, Instant checkedAt, boolean stale) {
}
