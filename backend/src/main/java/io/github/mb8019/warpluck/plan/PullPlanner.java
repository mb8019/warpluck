package io.github.mb8019.warpluck.plan;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

import io.github.mb8019.warpluck.game.BannerType;
import io.github.mb8019.warpluck.game.Game;
import io.github.mb8019.warpluck.game.ItemKind;
import io.github.mb8019.warpluck.luck.BannerModel;

/**
 * 뽑기 계획: 운 분석과 같은 확률 모델(BannerModel)로 "앞으로 n번 뽑으면 원하는 픽업을 얻을 확률"을 정확히 계산한다.
 *
 * <p>상태는 (얻은 개수, 다음이 확정인지, 마지막 최고 등급 이후 횟수)이고, 한 번 뽑을 때마다
 * <ul>
 *   <li>최고 등급이 안 나오면 횟수만 1 늘고</li>
 *   <li>나오면 확정이 아닐 때 wantedRate 확률로 원하는 픽업(개수 +1, 확정 풀림), 아니면 픽뚫(다음은 확정)</li>
 * </ul>
 * 으로 옮겨 간다. 모든 경우의 확률을 그대로 더하므로(시뮬레이션이 아니다) 결과가 매번 같다.
 *
 * <p>게임마다 한정 캐릭터 배너와 한정 무기 배너 하나씩만 다룬다 (콜라보·복각 배너는 같은 구조라 같은 숫자가 나온다):
 * <ul>
 *   <li>원신 무기: 픽업 무기가 둘이라 원하는 무기는 75% × 1/2 = 37.5%, 놓치면 신의 궤도(운명 포인트 1)로 다음은 확정</li>
 *   <li>명조 무기: 5성은 늘 픽업 무기라 놓치는 일이 없다</li>
 *   <li>그 밖에는 배너의 픽업 확률(featuredRate) 그대로: 원신 캐릭터 55%, 스타레일 캐릭터 56.25%, 광추·W-엔진 75%, 젠레스·명조 캐릭터 50%</li>
 * </ul>
 */
public final class PullPlanner {

    /** 목표 개수 한도: 캐릭터는 명함 + 돌파 6, 무기는 재련 5 */
    public static final int MAX_CHARACTER_COPIES = 7;
    public static final int MAX_WEAPON_COPIES = 5;
    /** 뽑을 횟수 한도 (가장 나쁜 경우인 14번 × 90회 = 1,260회보다 넉넉히) */
    public static final int MAX_PULLS = 2000;
    private static final double[] THRESHOLDS = {0.5, 0.75, 0.9, 0.99};
    /** 그래프에 찍는 점 수 (대략) */
    private static final int CURVE_POINTS = 36;

    private PullPlanner() {
    }

    /** 이 게임에서 계산할 수 있는 배너: 한정 캐릭터, 한정 무기 순서 */
    public static List<PullPlan.Option> options(Game game) {
        List<PullPlan.Option> out = new ArrayList<>();
        for (String key : keys(game)) {
            BannerType banner = banner(game, key).orElseThrow();
            boolean weapon = banner.itemKind() == ItemKind.EQUIPMENT;
            double wanted = wantedRate(game, banner);
            out.add(new PullPlan.Option(banner.key(), banner.label(), weapon, weapon ? MAX_WEAPON_COPIES : MAX_CHARACTER_COPIES,
                    banner.model().hardPity() - 1, wanted, wanted < 1.0));
        }
        return List.copyOf(out);
    }

    private static List<String> keys(Game game) {
        return switch (game) {
            case GENSHIN, WUTHERING_WAVES -> List.of("CHARACTER_EVENT", "WEAPON_EVENT");
            case STAR_RAIL -> List.of("CHARACTER_EVENT", "LIGHT_CONE_EVENT");
            case ZZZ -> List.of("AGENT_EVENT", "W_ENGINE_EVENT");
        };
    }

    private static Optional<BannerType> banner(Game game, String key) {
        return game.banners().stream().filter(banner -> banner.key().equals(key)).findFirst();
    }

    /** 확정이 아닐 때 최고 등급이 "원하는" 픽업일 확률 */
    static double wantedRate(Game game, BannerType banner) {
        if (game == Game.GENSHIN && banner.key().equals("WEAPON_EVENT")) {
            // 픽업 무기 두 개가 같은 확률로 나온다
            return banner.model().featuredRate() / 2;
        }
        return banner.model().featuredRate();
    }

    /**
     * 계획을 계산한다. 값이 범위를 벗어나면 IllegalArgumentException (메시지는 화면에 그대로 보여 줘도 된다)
     *
     * @param bannerKey null이면 첫 배너 (한정 캐릭터)
     */
    public static PullPlan plan(Game game, String bannerKey, int pity, boolean guaranteed, int copies, int pulls) {
        return plan(game.slug(), options(game), key -> banner(game, key).orElseThrow().model(), bannerKey, pity, guaranteed, copies, pulls);
    }

    /**
     * 게임 목록(Game)에 없는 게임도 같은 계산을 쓴다 (실버 팰리스처럼 기록을 불러오지 않는 게임).
     *
     * @param options 고를 수 있는 배너 (첫 번째가 기본)
     * @param models  배너 key → 확률 모델
     */
    public static PullPlan plan(String game, List<PullPlan.Option> options, Function<String, BannerModel> models, String bannerKey, int pity,
            boolean guaranteed, int copies, int pulls) {
        PullPlan.Option option = bannerKey == null ? options.getFirst()
                : options.stream().filter(candidate -> candidate.key().equals(bannerKey)).findFirst()
                        .orElseThrow(() -> new IllegalArgumentException("이 배너는 뽑기 계획을 계산하지 않아요."));
        if (pity < 0 || pity > option.maxPity()) {
            throw new IllegalArgumentException("지금 스택은 0~" + option.maxPity() + " 사이로 넣어 주세요.");
        }
        if (copies < 1 || copies > option.maxCopies()) {
            throw new IllegalArgumentException("목표 개수는 1~" + option.maxCopies() + "개 사이로 넣어 주세요.");
        }
        if (pulls < 0 || pulls > MAX_PULLS) {
            throw new IllegalArgumentException("뽑을 횟수는 0~" + MAX_PULLS + " 사이로 넣어 주세요.");
        }
        BannerModel model = models.apply(option.key());
        // 늘 픽업인 배너에서는 확정 여부가 뜻이 없다
        boolean certain = guaranteed && option.guaranteeAfterMiss();
        double[] cdf = cumulative(model, option.wantedRate(), pity, certain, copies);
        int worst = cdf.length - 1;
        double expected = 0.0;
        for (int n = 0; n < worst; n++) {
            expected += 1.0 - cdf[n];
        }
        List<PullPlan.Needed> needed = new ArrayList<>();
        for (double threshold : THRESHOLDS) {
            needed.add(new PullPlan.Needed(threshold, firstAtLeast(cdf, threshold)));
        }
        return new PullPlan(game, option.key(), option.label(), pity, certain, copies, pulls, cdf[Math.min(pulls, worst)], expected, worst,
                List.copyOf(needed), curve(cdf), model.hardPity(), Math.min(model.softPityStart(), model.hardPity()), option.wantedRate(),
                option.guaranteeAfterMiss(), options);
    }

    /**
     * cdf[n] = n번 안에 원하는 픽업을 copies개 얻을 확률 (n = 0..가장 나쁜 경우의 횟수, 마지막 값은 1)
     *
     * @param pity       마지막 최고 등급 이후 횟수 (0..천장-1)
     * @param guaranteed 다음 최고 등급이 확정인지
     */
    static double[] cumulative(BannerModel model, double wantedRate, int pity, boolean guaranteed, int copies) {
        int hard = model.hardPity();
        boolean canMiss = wantedRate < 1.0;
        // 가장 나쁜 경우: 매번 천장, 확정이 아닐 때마다 픽뚫
        int tops = canMiss ? 2 * copies - (guaranteed ? 1 : 0) : copies;
        int worst = tops * hard - pity;
        // state[c][g][p]: 원하는 픽업을 c개 얻었고, 다음이 확정(g=1)이며, 마지막 최고 등급 이후 p번 뽑은 확률
        double[][][] state = new double[copies][2][hard];
        state[0][guaranteed ? 1 : 0][pity] = 1.0;
        double[] cdf = new double[worst + 1];
        double done = 0.0;
        for (int n = 1; n <= worst; n++) {
            double[][][] next = new double[copies][2][hard];
            for (int c = 0; c < copies; c++) {
                for (int g = 0; g < 2; g++) {
                    for (int p = 0; p < hard; p++) {
                        double mass = state[c][g][p];
                        if (mass == 0.0) {
                            continue;
                        }
                        double rate = model.rate(p + 1);
                        if (rate < 1.0) {
                            next[c][g][p + 1] += mass * (1.0 - rate);
                        }
                        double win = g == 1 ? 1.0 : wantedRate;
                        double hit = mass * rate * win;
                        if (c + 1 == copies) {
                            done += hit;
                        } else {
                            next[c + 1][0][0] += hit;
                        }
                        if (win < 1.0) {
                            next[c][1][0] += mass * rate * (1.0 - win);
                        }
                    }
                }
            }
            state = next;
            cdf[n] = Math.min(1.0, done);
        }
        // 마지막은 확정이다 (더한 값의 오차를 지운다)
        cdf[worst] = 1.0;
        return cdf;
    }

    /** 확률이 threshold 이상이 되는 가장 적은 횟수 */
    private static int firstAtLeast(double[] cdf, double threshold) {
        for (int n = 0; n < cdf.length; n++) {
            if (cdf[n] >= threshold) {
                return n;
            }
        }
        return cdf.length - 1;
    }

    /** 그래프용 점: 처음부터 끝까지 같은 간격(5의 배수)으로, 마지막 횟수는 꼭 넣는다 */
    private static List<PullPlan.Point> curve(double[] cdf) {
        int worst = cdf.length - 1;
        int step = Math.max(1, (int) Math.ceil(worst / (double) CURVE_POINTS / 5.0) * 5);
        if (worst <= CURVE_POINTS) {
            step = 1;
        }
        List<PullPlan.Point> points = new ArrayList<>();
        for (int n = step; n < worst; n += step) {
            points.add(new PullPlan.Point(n, cdf[n]));
        }
        points.add(new PullPlan.Point(worst, 1.0));
        return List.copyOf(points);
    }
}
