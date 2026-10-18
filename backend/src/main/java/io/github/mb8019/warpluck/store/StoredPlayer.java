package io.github.mb8019.warpluck.store;

import java.time.Instant;

import io.github.mb8019.warpluck.game.Game;

/**
 * @param fullHistory 저장할 때 "첫 뽑기부터 기록이 다 있어요"를 골랐는지
 */
public record StoredPlayer(Game game, String uid, boolean fullHistory, Instant updatedAt, int recordCount) {
}
