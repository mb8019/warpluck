package io.github.mb8019.warpluck.api;

import java.util.Arrays;
import java.util.List;

import io.github.mb8019.warpluck.game.Game;

/** 화면이 게임 탭·배너 이름·천장 표시에 쓰는 게임 정보 */
public record GameCatalog(
        String slug,
        String label,
        String pullTerm,
        String topRarityLabel,
        List<Banner> banners) {

    /**
     * @param softPityStart 천장 막대에 표시할 소프트 천장 시작 지점
     * @param featuredRate  픽업 확률 (50/50이면 0.5)
     */
    public record Banner(String key, String label, int hardPity, int softPityStart, boolean scored, boolean hasFeatured,
            double featuredRate) {
    }

    static List<GameCatalog> all() {
        return Arrays.stream(Game.values()).map(GameCatalog::of).toList();
    }

    static GameCatalog of(Game game) {
        return new GameCatalog(game.slug(), game.label(), game.pullTerm(), game.topRarityLabel(),
                game.banners().stream()
                        .map(banner -> new Banner(banner.key(), banner.label(), banner.model().hardPity(),
                                Math.min(banner.model().softPityStart(), banner.model().hardPity()), banner.scored(),
                                banner.hasFeatured(), banner.model().featuredRate()))
                        .toList());
    }
}
