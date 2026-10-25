package io.github.mb8019.warpluck.store;

import java.time.Instant;

import io.github.mb8019.warpluck.game.Game;

/**
 * @param fullHistory 저장된 기록이 계정의 첫 뽑기부터 있는지 ("첫 뽑기부터 기록이 다 있어요"를 고른 저장이 있었고, 그보다 오래된 기록이 없었을 때)
 * @param refetchFull 저장된 기록 사이에 빈 곳이 있을 수 있어서, 다음에 불러올 때 저장된 기록에서 멈추지 않고 끝까지 받아야 하는지
 *                    (젠레스가 배너마다 첫 몇 개만 받던 때 저장한 계정, V4 마이그레이션)
 */
public record StoredPlayer(Game game, String uid, boolean fullHistory, Instant updatedAt, int recordCount, boolean refetchFull) {
}
