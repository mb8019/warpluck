package io.github.mb8019.warpluck.analysis;

import java.util.ArrayList;
import java.util.List;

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

    /**
     * @param fullHistory false면 게임이 6개월 기록만 주기 때문에 첫 5성 전 구간의 시작 천장 횟수를 모른다고 보고,
     *                    그 구간을 운 계산에서 빼고 첫 픽업 판정도 UNKNOWN으로 둔다.
     */
    public PoolReport analyze(Game game, BannerType pool, List<GachaRecord> records, boolean fullHistory) {
        List<GachaRecord> sorted = records.stream().sorted(GachaRecord.CHRONOLOGICAL).toList();
        BannerModel model = pool.model();

        List<FiveStarPull> fiveStars = new ArrayList<>();
        int pity = 0;
        int fourStars = 0;
        int excludedPulls = 0;
        boolean seenFiveStar = false;
        Boolean guaranteed = pool.hasFeatured() && fullHistory ? Boolean.FALSE : null;
        int played = 0;
        int won = 0;

        for (GachaRecord record : sorted) {
            pity++;
            if (game.isSecond(record.rank())) {
                fourStars++;
            }
            if (!game.isTop(record.rank())) {
                continue;
            }

            Outcome outcome = Outcome.NONE;
            if (pool.hasFeatured()) {
                StandardPool.Match match = standardPool.match(game, record);
                if (match == StandardPool.Match.STANDARD) {
                    // 픽뚫은 상태를 몰라도 확실하다: 확정 상태에서는 상시가 나올 수 없으므로
                    outcome = Outcome.LOST;
                    played++;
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
            boolean counted = !pool.scored() || fullHistory || seenFiveStar;
            if (!counted) {
                excludedPulls += pity;
            }
            fiveStars.add(new FiveStarPull(record.name(), record.itemId(), record.time(), pity, outcome, counted));
            seenFiveStar = true;
            pity = 0;
        }

        // 마지막 5성 이후 구간은 시작점(천장 0)을 알 때만 계산에 넣을 수 있다
        boolean startKnown = fullHistory || seenFiveStar;
        LuckScore luck = pool.scored() && startKnown ? luckOf(model, fiveStars, pity) : null;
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
                fullHistory || seenFiveStar,
                pool.hasFeatured() ? guaranteed : null,
                excludedPulls,
                luck,
                fiftyFifty);
    }

    private static LuckScore luckOf(BannerModel model, List<FiveStarPull> fiveStars, int currentPity) {
        List<FiveStarPull> counted = fiveStars.stream().filter(FiveStarPull::counted).toList();
        int count = counted.size();
        int completedPulls = counted.stream().mapToInt(FiveStarPull::pity).sum();
        int pulls = completedPulls + currentPity;
        if (pulls == 0) {
            return null;
        }
        double expected = LuckCalculator.expectedValue(LuckCalculator.pityDistribution(model));
        return new LuckScore(
                count,
                completedPulls,
                pulls,
                count == 0 ? null : round1((double) completedPulls / count),
                round1(expected),
                displayPercent(LuckCalculator.pityTopPercent(model, count, completedPulls, pulls)));
    }

    static double round1(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    /** 화면에 "상위 0.0%"·"상위 100.0%"가 나오지 않도록 0.1~99.9로 자른다 (합칠 때는 원래 값을 쓴다) */
    static double displayPercent(double percent) {
        return round1(Math.min(99.9, Math.max(0.1, percent)));
    }
}
