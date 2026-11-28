package io.github.mb8019.warpluck.gacha;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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

    /** 워프 기록 화면에서 아이콘이 보이도록 쓰는 실제 아이템. 픽업 판정이 어긋나지 않게 상시·초대 후보에 든 적 없는 한정만 고른다 */
    record SampleItem(String id, String name, String type) {
    }

    static final Map<Game, Map<ItemKind, List<SampleItem>>> FEATURED = Map.of(
            Game.GENSHIN, Map.of(
                    ItemKind.CHARACTER, List.of(new SampleItem("10000052", "라이덴 쇼군", "캐릭터"),
                            new SampleItem("10000073", "나히다", "캐릭터"), new SampleItem("10000089", "푸리나", "캐릭터"),
                            new SampleItem("10000046", "호두", "캐릭터"), new SampleItem("10000030", "종려", "캐릭터")),
                    ItemKind.EQUIPMENT, List.of(new SampleItem("11509", "안개를 가르는 회광", "무기"),
                            new SampleItem("13509", "예초의 번개", "무기"), new SampleItem("15507", "극지의 별", "무기"),
                            new SampleItem("12512", "판정", "무기"))),
            Game.STAR_RAIL, Map.of(
                    ItemKind.CHARACTER, List.of(new SampleItem("1310", "반디", "캐릭터"), new SampleItem("1308", "아케론", "캐릭터"),
                            new SampleItem("1212", "경류", "캐릭터"), new SampleItem("1309", "로빈", "캐릭터")),
                    ItemKind.EQUIPMENT, List.of(new SampleItem("23026", "찬란하게 빛나는 밤", "광추"),
                            new SampleItem("23024", "흘러가는 강가를 따라", "광추"), new SampleItem("23014", "이 몸이 검이니", "광추"),
                            new SampleItem("23020", "순수 사유의 세례", "광추"))),
            Game.ZZZ, Map.of(
                    ItemKind.CHARACTER, List.of(new SampleItem("1191", "엘렌", "에이전트"), new SampleItem("1091", "미야비", "에이전트"),
                            new SampleItem("1201", "하루마사", "에이전트")),
                    ItemKind.EQUIPMENT, List.of(new SampleItem("14119", "심해 방문객", "W-엔진"),
                            new SampleItem("14109", "싸락눈 내린 별각", "W-엔진"))),
            Game.WUTHERING_WAVES, Map.of(
                    ItemKind.CHARACTER, List.of(new SampleItem("1404", "기염", "공명자"), new SampleItem("1304", "금희", "공명자"),
                            new SampleItem("1205", "장리", "공명자"), new SampleItem("1603", "카멜리아", "공명자"),
                            new SampleItem("1409", "카르티시아", "공명자")),
                    ItemKind.EQUIPMENT, List.of(new SampleItem("21010016", "청룡의 천장", "무기"),
                            new SampleItem("21020016", "솟아오르는 화염", "무기"), new SampleItem("21050016", "꼭두각시의 손", "무기"),
                            new SampleItem("21030016", "죽음과 춤", "무기"))));

    static final Map<Game, List<SampleItem>> SECOND_RANK = Map.of(
            Game.GENSHIN, List.of(new SampleItem("10000032", "베넷", "캐릭터"), new SampleItem("11401", "페보니우스 검", "무기"),
                    new SampleItem("10000025", "행추", "캐릭터"), new SampleItem("15401", "페보니우스 활", "무기"),
                    new SampleItem("10000023", "향릉", "캐릭터"), new SampleItem("14401", "페보니우스 비전", "무기"),
                    new SampleItem("10000031", "피슬", "캐릭터"), new SampleItem("12401", "페보니우스 대검", "무기")),
            Game.STAR_RAIL, List.of(new SampleItem("1001", "Mar. 7th", "캐릭터"), new SampleItem("21000", "수술 후의 대화", "광추"),
                    new SampleItem("1002", "단항", "캐릭터"), new SampleItem("21001", "밤 인사와 잠든 얼굴", "광추"),
                    new SampleItem("1009", "아스타", "캐릭터"), new SampleItem("1105", "나타샤", "캐릭터")),
            Game.ZZZ, List.of(new SampleItem("1011", "엔비", "에이전트"), new SampleItem("13001", "거리의 슈퍼스타", "W-엔진"),
                    new SampleItem("1031", "니콜", "에이전트"), new SampleItem("13002", "시간의 파편", "W-엔진"),
                    new SampleItem("1081", "빌리", "에이전트"), new SampleItem("1061", "코린", "에이전트")),
            Game.WUTHERING_WAVES, List.of(new SampleItem("1102", "산화", "공명자"), new SampleItem("21010024", "기묘한 울림", "무기"),
                    new SampleItem("1402", "양양", "공명자"), new SampleItem("21020024", "행진의 서곡", "무기"),
                    new SampleItem("1202", "치샤", "공명자"), new SampleItem("1601", "도기", "공명자")));

    private final StandardPool standardPool;

    public GachaSimulator(StandardPool standardPool) {
        this.standardPool = standardPool;
    }

    public List<GachaRecord> simulate(Game game, long seed) {
        // 한 번 미리 돌려 배너마다 쉬는 날이 얼마나 되는지 세고, 그걸로 기록이 여러 달에 걸치도록 시간을 정해 다시 돌린다.
        // 두 번 모두 같은 난수를 쓰므로 뽑기 결과는 같다
        Clock rehearsal = new Clock(List.of());
        simulate(game, seed, rehearsal);
        return simulate(game, seed, new Clock(rehearsal.spans()));
    }

    private List<GachaRecord> simulate(Game game, long seed, Clock clock) {
        // 이웃한 seed끼리 첫 난수가 비슷한 java.util.Random의 약점을 피하려고 섞는다
        Random random = new Random(seed * 0x9E3779B97F4A7C15L + game.ordinal());
        List<GachaRecord> records = new ArrayList<>();
        for (BannerType banner : game.banners()) {
            clock.nextBanner();
            records.addAll(simulateBanner(game, banner, pullsFor(banner, random), random, clock));
        }
        return records;
    }

    private static int pullsFor(BannerType banner, Random random) {
        return switch (banner.key()) {
            case "CHARACTER_EVENT", "AGENT_EVENT" -> 300 + random.nextInt(400);
            case "WEAPON_EVENT", "LIGHT_CONE_EVENT", "W_ENGINE_EVENT" -> 80 + random.nextInt(160);
            case "STANDARD" -> 60 + random.nextInt(120);
            // 가끔 열리거나 고른 사람만 뽑는 배너는 셋 중 하나만 기록이 있다
            case "CHRONICLED", "COLLAB_CHARACTER", "COLLAB_LIGHT_CONE", "COLLAB_WEAPON", "AGENT_RESCREENING", "W_ENGINE_REVERBERATION" ->
                    random.nextInt(3) == 0 ? 40 + random.nextInt(80) : 0;
            case "BANGBOO" -> 30 + random.nextInt(120);
            // 명조
            case "CHARACTER_REVERB", "WEAPON_REVERB", "STANDARD_WEAPON" -> random.nextInt(3) == 0 ? 30 + random.nextInt(60) : 0;
            case "CHARACTER_NEW_VOYAGE", "WEAPON_NEW_VOYAGE", "GIVEBACK_CHOICE" -> 0;
            case "BEGINNER_CHOICE" -> random.nextInt(2) == 0 ? 30 + random.nextInt(50) : 0;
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
        int secondCount = 0;
        List<SampleItem> featuredItems = FEATURED.getOrDefault(game, Map.of()).getOrDefault(banner.itemKind(), List.of());
        // 뱅부는 아이콘이 없어서 그대로 둔다
        List<SampleItem> secondItems = banner.itemKind() == ItemKind.BANGBOO ? List.of() : SECOND_RANK.getOrDefault(game, List.of());

        for (int i = 0; i < pulls; i++) {
            pity++;
            secondPity++;
            String itemId;
            String name;
            String type = noun;
            int rank;
            if (random.nextDouble() < model.rate(pity)) {
                rank = topRank;
                // 명조 무기 이벤트·메아리 튜닝은 5성이 늘 픽업 무기다 (판정할 것이 없어서 hasFeatured는 false)
                boolean alwaysFeatured = game.provider() == Game.Provider.KURO && !banner.standard() && model.featuredRate() >= 1.0;
                boolean featured = standard.isEmpty() || alwaysFeatured
                        || banner.hasFeatured() && (guaranteed || random.nextDouble() < model.featuredRate());
                if (featured && !featuredItems.isEmpty()) {
                    SampleItem item = featuredItems.get(featuredCount++ % featuredItems.size());
                    itemId = item.id();
                    name = "[샘플] " + item.name();
                    type = item.type();
                    guaranteed = false;
                } else if (featured) {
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
                // 4성 보장 횟수는 5성이 나와도 이어진다 (게임과 같고, 기록 화면의 4성 횟수도 이렇게 센다)
            } else if (secondPity >= SECOND_RANK_PITY || random.nextDouble() < SECOND_RANK_RATE) {
                rank = topRank - 1;
                if (secondItems.isEmpty()) {
                    itemId = "8%d0001".formatted(banner.itemKind().ordinal());
                    name = "[샘플] %s %s".formatted(game.topRank() == 5 ? "4성" : "A급", noun);
                } else {
                    SampleItem item = secondItems.get(secondCount++ % secondItems.size());
                    itemId = item.id();
                    name = "[샘플] " + item.name();
                    type = item.type();
                }
                secondPity = 0;
            } else {
                rank = topRank - 2;
                itemId = "70001";
                name = "[샘플] 일반 아이템";
            }
            records.add(new GachaRecord(clock.nextId(), SAMPLE_UID, banner.queryValue(), "0", itemId, name,
                    type, rank, clock.nextTime(random)));
        }
        return records;
    }

    private static String noun(Game game, ItemKind kind) {
        return switch (kind) {
            case CHARACTER -> switch (game) {
                case ZZZ -> "에이전트";
                case WUTHERING_WAVES -> "공명자";
                default -> "캐릭터";
            };
            case EQUIPMENT -> switch (game) {
                case GENSHIN, WUTHERING_WAVES -> "무기";
                case STAR_RAIL -> "광추";
                case ZZZ -> "W-엔진";
            };
            case BANGBOO -> "뱅부";
        };
    }

    /**
     * 샘플 기록의 시간. 실제 플레이처럼 몇 분 간격으로 몰아서 뽑다가 가끔 며칠씩 쉰다.
     * 배너마다 따로 흐르고 모두 END 무렵에 끝나서, 많이 뽑은 배너일수록 더 오래전부터 이어진다 (달별 통계가 볼 만하도록 일곱 달에서 열여섯 달쯤)
     */
    private static final class Clock {
        /** 샘플 기록이 끝나는 때 */
        private static final LocalDateTime END = LocalDateTime.of(2026, 11, 15, 21, 0);
        /** 난수(0~89)가 이보다 작으면 쉰다. 쉬는 길이는 (난수 + 1) × REST_MINUTES */
        private static final int REST_BELOW = 3;
        private static final long REST_MINUTES = Duration.ofDays(10).toMinutes();

        /** 미리 돌려서 잰 배너별 전체 길이(분). 비어 있으면 미리 돌리는 중 */
        private final List<Long> known;
        private final List<Long> spans = new ArrayList<>();
        private LocalDateTime time = END;
        private long id = 1_775_000_000_000_000_000L;

        Clock(List<Long> known) {
            this.known = known;
        }

        /** 다음 배너로: 그 배너의 마지막 기록이 END에 오도록 시작 시간을 잡는다 */
        void nextBanner() {
            int banner = spans.size();
            spans.add(0L);
            time = END.minusMinutes(banner < known.size() ? known.get(banner) : 0);
        }

        List<Long> spans() {
            return List.copyOf(spans);
        }

        String nextId() {
            return Long.toString(++id);
        }

        String nextTime(Random random) {
            int step = random.nextInt(90);
            long minutes = step < REST_BELOW ? (step + 1) * REST_MINUTES : step;
            spans.set(spans.size() - 1, spans.getLast() + minutes);
            time = time.plusMinutes(minutes);
            return time.format(TIME_FORMAT);
        }
    }
}
