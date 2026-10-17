package io.github.mb8019.warpluck.analysis;

/**
 * @param winRate    한 번 이길 확률 (캐릭터 0.5, 광추 0.75)
 * @param topPercent 상위 몇 % (많이 이길수록 작아짐)
 */
public record FiftyFifty(int played, int won, double winRate, double topPercent) {
}
