package io.github.mb8019.warpluck.store;

/** 같은 묶음으로 이어진 다른 게임 계정 */
public record LinkedPlayer(String game, String uid) {
}
