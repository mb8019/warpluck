package io.github.mb8019.warpluck.gacha;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.springframework.stereotype.Component;

import io.github.mb8019.warpluck.config.WarpLuckProperties.StandardItem;
import io.github.mb8019.warpluck.game.BannerType;
import io.github.mb8019.warpluck.game.Game;
import io.github.mb8019.warpluck.game.ItemKind;
import io.github.mb8019.warpluck.game.StandardPool;
import io.github.mb8019.warpluck.luck.BannerModel;

/**
 * 확률 모델대로 가상의 뽑기 기록을 만든다. 게임이 없는 방문자도 사이트를 체험할 수 있게 하는 샘플 모드.
 */
@Component
public class GachaSimulator {

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final double SECOND_RANK_RATE = 0.051;
    private static final int SECOND_RANK_PITY = 10;
    private static final String SAMPLE_UID = "800000001";

    private final StandardPool standardPool;

    public GachaSimulator(StandardPool standardPool) {
        this.standardPool = standardPool;
    }

    public List<GachaRecord> simulate(Game game, long seed) {
        // 이웃한 seed끼리 첫 난수가 비슷한 java.util.Random의 약점을 피하려고 섞는다
        Random random = new Random(seed * 0x9E3779B97F4A7C15L + game.ordinal());
        Clock clock = new Clock(LocalDateTime.of(2026, 4, 1, 12, 0));
        List<GachaRecord> records = new ArrayList<>();
        for (BannerType banner : game.banners()) {
            records.addAll(simulateBanner(game, banner, pullsFor(banner, random), random, clock));
        }
        return records;
    }

    private static int pullsFor(BannerType banner, Random random) {
        return switch (banner.key()) {
            case "CHARACTER_EVENT", "AGENT_EVENT" -> 300 + random.nextInt(400);
            case "WEAPON_EVENT", "LIGHT_CONE_EVENT", "W_ENGINE_EVENT" -> 80 + random.nextInt(160);
            case "STANDARD" -> 60 + random.nextInt(120);
            case "CHRONICLED" -> random.nextInt(3) == 0 ? 40 + random.nextInt(80) : 0;
            case "BANGBOO" -> 30 + random.nextInt(120);
            case "BEGINNER" -> 20;
            default -> 50;
        };
    }

    private List<GachaRecord> simulateBanner(Game game, BannerType banner, int pulls, Random random, Clock clock) {
        BannerModel model = banner.model();
        List<StandardItem> standard = standardPool.items(game, banner.itemKind());
        String noun = noun(game, banner.itemKind());
        int topRank = game.topRank();
        List<GachaRecord> records = new ArrayList<>();
        int pity = 0;
        int secondPity = 0;
        boolean guaranteed = false;
        int featuredCount = 0;

        for (int i = 0; i < pulls; i++) {
            pity++;
            secondPity++;
            String itemId;
            String name;
            int rank;
            if (random.nextDouble() < model.rate(pity)) {
                rank = topRank;
                boolean featured = standard.isEmpty() || banner.hasFeatured() && (guaranteed || random.nextDouble() < model.featuredRate());
                if (featured) {
                    featuredCount++;
                    itemId = "9%d%04d".formatted(banner.itemKind().ordinal(), featuredCount);
                    name = "[샘플] 한정 %s #%d".formatted(noun, featuredCount);
                    guaranteed = false;
                } else {
                    StandardItem item = standard.get(random.nextInt(standard.size()));
                    itemId = item.id();
                    name = "[샘플] " + item.names().getFirst();
                    guaranteed = banner.hasFeatured();
                }
                pity = 0;
                secondPity = 0;
            } else if (secondPity >= SECOND_RANK_PITY || random.nextDouble() < SECOND_RANK_RATE) {
                rank = topRank - 1;
                itemId = "8%d0001".formatted(banner.itemKind().ordinal());
                name = "[샘플] %s %s".formatted(game.topRank() == 5 ? "4성" : "A급", noun);
                secondPity = 0;
            } else {
                rank = topRank - 2;
                itemId = "70001";
                name = "[샘플] 일반 아이템";
            }
            records.add(new GachaRecord(clock.nextId(), SAMPLE_UID, banner.queryValue(), "0", itemId, name,
                    noun, rank, clock.nextTime(random)));
        }
        return records;
    }

    private static String noun(Game game, ItemKind kind) {
        return switch (kind) {
            case CHARACTER -> game == Game.ZZZ ? "에이전트" : "캐릭터";
            case EQUIPMENT -> switch (game) {
                case GENSHIN -> "무기";
                case STAR_RAIL -> "광추";
                case ZZZ -> "W-엔진";
            };
            case BANGBOO -> "뱅부";
        };
    }

    private static final class Clock {
        private LocalDateTime time;
        private long id = 1_775_000_000_000_000_000L;

        Clock(LocalDateTime start) {
            this.time = start;
        }

        String nextId() {
            return Long.toString(++id);
        }

        String nextTime(Random random) {
            time = time.plusMinutes(random.nextInt(90));
            return time.format(TIME_FORMAT);
        }
    }
}
