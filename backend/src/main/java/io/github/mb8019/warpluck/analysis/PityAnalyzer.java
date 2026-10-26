package io.github.mb8019.warpluck.analysis;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Component;

import io.github.mb8019.warpluck.gacha.GachaRecord;
import io.github.mb8019.warpluck.game.BannerType;
import io.github.mb8019.warpluck.game.Game;
import io.github.mb8019.warpluck.game.StandardPool;
import io.github.mb8019.warpluck.luck.BannerModel;
import io.github.mb8019.warpluck.luck.LuckCalculator;

/** 천장을 공유하는 배너 하나의 기록에서 천장 횟수·픽업 판정·운 퍼센타일을 계산한다. */
@Component
public class PityAnalyzer {

    private final StandardPool standardPool;

    public PityAnalyzer(StandardPool standardPool) {
        this.standardPool = standardPool;
    }

    public PoolReport analyze(Game game, BannerType pool, List<GachaRecord> records, boolean fullHistory) {
        return analyze(game, pool, records, fullHistory, Set.of());
    }

    /**
     * @param fullHistory false면 게임이 보관 기간(6개월~1년)치 기록만 주기 때문에 첫 최고 등급 전 구간의 시작 천장 횟수를
     *                    모른다고 보고, 그 구간을 운 계산에서 빼고 첫 픽업 판정도 UNKNOWN으로 둔다.
     * @param gapIds      바로 앞의 기록이 빠졌을 수 있는 기록 id. 그 앞뒤로 이어지는 구간은 기록 시작과 똑같이
     *                    천장 횟수와 확정 여부를 모른다고 본다.
     */
    public PoolReport analyze(Game game, BannerType pool, List<GachaRecord> records, boolean fullHistory, Set<String> gapIds) {
        List<GachaRecord> sorted = records.stream().sorted(GachaRecord.CHRONOLOGICAL).toList();
        BannerModel model = pool.model();

        List<FiveStarPull> fiveStars = new ArrayList<>();
        List<HistoryPull> history = new ArrayList<>();
        int pity = 0;
        int fourStars = 0;
        // 그 아래 등급(4성)의 횟수: 마지막 4성 이후 몇 번째인지. 최고 등급이 나와도 이어서 센다 (게임의 4성 보장과 같다)
        int secondPity = 0;
        boolean secondKnown = fullHistory;
        // 지금 구간(직전 최고 등급 다음부터)에서 처음 기록한 history 위치
        int segmentStart = 0;
        int excludedPulls = 0;
        int gaps = 0;
        // 지금 진행 중인 구간의 시작(직전 최고 등급 직후)을 아는지
        boolean segmentKnown = fullHistory;
        Boolean guaranteed = pool.hasFeatured() && fullHistory ? Boolean.FALSE : null;
        int played = 0;
        int won = 0;

        for (GachaRecord record : sorted) {
            if (gapIds.contains(record.id()) && !sorted.getFirst().id().equals(record.id())) {
                // 사이에 사라진 기록이 있을 수 있다: 이 구간의 길이도, 그 사이에 픽뚫했는지도 모른다
                segmentKnown = false;
                secondKnown = false;
                guaranteed = null;
                gaps++;
            } else if (gapIds.contains(record.id())) {
                // 이 배너의 저장된 첫 기록 앞이 끊긴 것: 기록 시작과 같다
                gaps++;
            }
            pity++;
            secondPity++;
            if (game.isSecond(record.rank())) {
                fourStars++;
                history.add(new HistoryPull(record.name(), record.itemId(), record.itemType(), record.rank(), record.time(),
                        secondPity, secondKnown, null));
                secondPity = 0;
                secondKnown = true;
            }
            if (!game.isTop(record.rank())) {
                continue;
            }

            if (pool.scored() && pity > model.hardPity()) {
                // 천장보다 긴 구간은 있을 수 없다: 사이 기록이 빠진 것이므로 끊긴 곳처럼 길이도, 그 사이 픽뚫 여부도 모른다
                // (운 계산을 하지 않는 초심자 배너는 따질 필요가 없다)
                segmentKnown = false;
                secondKnown = false;
                guaranteed = null;
                gaps++;
                // 빠진 기록이 구간 어디에 있었는지 모르므로, 이 구간 안의 4성 횟수도 정확하지 않다
                for (int i = segmentStart; i < history.size(); i++) {
                    history.set(i, history.get(i).withPityExact(false));
                }
            }

            Outcome outcome = Outcome.NONE;
            if (pool.hasFeatured()) {
                StandardPool.Match match = standardPool.match(game, record);
                if (match == StandardPool.Match.STANDARD) {
                    // 픽뚫은 상태를 몰라도 확실하다: 확정 상태에서는 상시가 나올 수 없으므로.
                    // 다만 50/50 집계에는 직전 상태가 "확정 아님"으로 알려진 판정만 넣는다. 모르는 상태에서 진 것만 세면
                    // (이긴 경우는 확정 픽업과 구분이 안 돼서 못 세므로) 패배 쪽으로 치우친다.
                    outcome = Outcome.LOST;
                    if (Boolean.FALSE.equals(guaranteed)) {
                        played++;
                    }
                    guaranteed = Boolean.TRUE;
                } else if (match == StandardPool.Match.AMBIGUOUS && !Boolean.TRUE.equals(guaranteed)) {
                    // 픽뚫(초대 후보)인지 자기 복각 픽업인지 기록만으로는 알 수 없다. 이후 확정 여부도 모르게 된다
                    outcome = Outcome.UNKNOWN;
                    guaranteed = null;
                } else {
                    if (guaranteed == null) {
                        outcome = Outcome.UNKNOWN;
                    } else if (guaranteed) {
                        outcome = Outcome.GUARANTEED;
                    } else {
                        outcome = Outcome.WON;
                        played++;
                        won++;
                    }
                    guaranteed = Boolean.FALSE;
                }
            }

            // 운 계산 대상이 아닌 배너(초심자)는 뺄 구간도 없다
            boolean counted = !pool.scored() || segmentKnown;
            if (!counted) {
                excludedPulls += pity;
            }
            fiveStars.add(new FiveStarPull(record.name(), record.itemId(), record.time(), pity, outcome, counted));
            history.add(new HistoryPull(record.name(), record.itemId(), record.itemType(), record.rank(), record.time(),
                    pity, segmentKnown, pool.hasFeatured() ? outcome : null));
            segmentStart = history.size();
            segmentKnown = true;
            pity = 0;
        }

        // 마지막 최고 등급 이후 구간은 시작점(천장 0)을 알 때만 계산에 넣을 수 있다
        LuckScore luck = null;
        if (pool.scored()) {
            if (segmentKnown) {
                luck = luckOf(model, fiveStars, pity);
            } else if (fiveStars.stream().anyMatch(FiveStarPull::counted)) {
                // 끊긴 구간 뒤로 아직 최고 등급이 없으면, 끊기기 전까지 완료된 구간만으로 계산한다
                luck = luckOf(model, fiveStars, 0);
            }
        }
        FiftyFifty fiftyFifty = pool.hasFeatured() && played > 0
                ? new FiftyFifty(played, won, model.featuredRate(),
                        displayPercent(LuckCalculator.coinTopPercent(played, won, model.featuredRate())))
                : null;

        return new PoolReport(
                pool.key(),
                pool.label(),
                sorted.size(),
                fourStars,
                List.copyOf(fiveStars),
                model.hardPity(),
                pity,
                segmentKnown,
                pool.hasFeatured() ? guaranteed : null,
                excludedPulls,
                gaps,
                List.copyOf(history),
                luck,
                fiftyFifty);
    }

    private static LuckScore luckOf(BannerModel model, List<FiveStarPull> fiveStars, int currentPity) {
        List<FiveStarPull> counted = fiveStars.stream().filter(FiveStarPull::counted).toList();
        int completedPulls = counted.stream().mapToInt(FiveStarPull::pity).sum();
        return luckOf(model, counted.size(), completedPulls, completedPulls + currentPity);
    }

    /** 최고 등급 count개를 completedPulls회 만에 얻고 모두 pulls회 뽑았을 때의 운. 뽑은 적이 없으면 null */
    public static LuckScore luckOf(BannerModel model, int count, int completedPulls, int pulls) {
        if (pulls == 0) {
            return null;
        }
        double expected = LuckCalculator.expectedValue(LuckCalculator.pityDistribution(model));
        LuckCalculator.Rank rank = LuckCalculator.pityRank(model, count, completedPulls, pulls);
        return new LuckScore(
                count,
                completedPulls,
                pulls,
                count == 0 ? null : round1((double) completedPulls / count),
                round1(expected),
                displayPercent(rank.topPercent()),
                rank.topPercent(),
                LuckCalculator.bannerScore(model, rank, pulls));
    }

    static double round1(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    /** 화면에 "상위 0.0%"·"상위 100.0%"가 나오지 않도록 0.1~99.9로 자른다 (합칠 때는 원래 값을 쓴다) */
    public static double displayPercent(double percent) {
        return round1(Math.min(99.9, Math.max(0.1, percent)));
    }
}
