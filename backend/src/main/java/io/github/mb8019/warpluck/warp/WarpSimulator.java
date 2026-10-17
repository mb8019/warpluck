package io.github.mb8019.warpluck.warp;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import org.springframework.stereotype.Component;

import io.github.mb8019.warpluck.config.WarpLuckProperties;
import io.github.mb8019.warpluck.luck.BannerModel;

/**
 * 확률 모델대로 가상의 워프 기록을 만든다. 게임이 없는 방문자도 사이트를 체험할 수 있게 하는 샘플 모드.
 */
@Component
public class WarpSimulator {

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final double FOUR_STAR_RATE = 0.051;
    private static final int FOUR_STAR_PITY = 10;
    private static final String SAMPLE_UID = "800000001";

    private final List<String> standardCharacters;
    private final List<String> standardLightCones;

    public WarpSimulator(WarpLuckProperties properties) {
        // 캐릭터 ID는 4자리, 광추 ID는 5자리
        this.standardCharacters = properties.standardFiveStars().stream().filter(id -> id.length() == 4).sorted().toList();
        this.standardLightCones = properties.standardFiveStars().stream().filter(id -> id.length() == 5).sorted().toList();
    }

    public Map<GachaPool, List<WarpRecord>> simulate(long seed) {
        Random random = new Random(seed);
        Clock clock = new Clock(LocalDateTime.of(2026, 4, 1, 12, 0));
        Map<GachaPool, List<WarpRecord>> byPool = new EnumMap<>(GachaPool.class);
        byPool.put(GachaPool.DEPARTURE, simulatePool(GachaPool.DEPARTURE, 50, random, clock));
        byPool.put(GachaPool.STANDARD, simulatePool(GachaPool.STANDARD, 60 + random.nextInt(120), random, clock));
        byPool.put(GachaPool.CHARACTER_EVENT, simulatePool(GachaPool.CHARACTER_EVENT, 300 + random.nextInt(400), random, clock));
        byPool.put(GachaPool.LIGHT_CONE_EVENT, simulatePool(GachaPool.LIGHT_CONE_EVENT, 80 + random.nextInt(160), random, clock));
        return byPool;
    }

    private List<WarpRecord> simulatePool(GachaPool pool, int pulls, Random random, Clock clock) {
        BannerModel model = pool.model();
        boolean lightCone = pool == GachaPool.LIGHT_CONE_EVENT;
        List<String> standardPool = lightCone ? standardLightCones : standardCharacters;
        List<WarpRecord> records = new ArrayList<>();
        int pity = 0;
        int fourStarPity = 0;
        boolean guaranteed = false;
        int featuredCount = 0;

        for (int i = 0; i < pulls; i++) {
            pity++;
            fourStarPity++;
            String itemId;
            String name;
            int rank;
            if (random.nextDouble() < model.rate(pity)) {
                rank = 5;
                boolean featured = pool.hasFeatured() && (guaranteed || random.nextDouble() < model.featuredRate());
                if (featured) {
                    featuredCount++;
                    itemId = (lightCone ? "29" : "19") + "%03d".formatted(featuredCount);
                    name = "[샘플] 한정 %s #%d".formatted(lightCone ? "광추" : "캐릭터", featuredCount);
                    guaranteed = false;
                } else {
                    itemId = standardPool.get(random.nextInt(standardPool.size()));
                    name = "[샘플] 상시 %s %s".formatted(lightCone ? "광추" : "캐릭터", itemId);
                    guaranteed = pool.hasFeatured();
                }
                pity = 0;
                fourStarPity = 0;
            } else if (fourStarPity >= FOUR_STAR_PITY || random.nextDouble() < FOUR_STAR_RATE) {
                rank = 4;
                itemId = lightCone ? "21000" : "1001";
                name = "[샘플] 4성";
                fourStarPity = 0;
            } else {
                rank = 3;
                itemId = "20000";
                name = "[샘플] 3성 광추";
            }
            records.add(new WarpRecord(clock.nextId(), SAMPLE_UID, pool.gachaType(), "0", itemId, name,
                    lightCone || rank == 3 ? "광추" : "캐릭터", rank, clock.nextTime(random)));
        }
        return records;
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
