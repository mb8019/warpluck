package io.github.mb8019.warpluck.store;

import java.time.Instant;

import io.github.mb8019.warpluck.game.Game;

/**
 * @param fullHistory 저장된 기록이 계정의 첫 뽑기부터 있는지 ("첫 뽑기부터 기록이 다 있어요"를 고른 저장이 있었고, 그보다 오래된 기록이 없었을 때)
 */
public record StoredPlayer(Game game, String uid, boolean fullHistory, Instant updatedAt, int recordCount) {
}
