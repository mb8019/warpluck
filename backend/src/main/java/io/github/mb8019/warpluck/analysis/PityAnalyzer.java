package io.github.mb8019.warpluck.analysis;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Component;

import io.github.mb8019.warpluck.config.WarpLuckProperties;
import io.github.mb8019.warpluck.luck.BannerModel;
import io.github.mb8019.warpluck.luck.LuckCalculator;
import io.github.mb8019.warpluck.warp.GachaPool;
import io.github.mb8019.warpluck.warp.WarpRecord;

/** 배너 종류 하나의 기록에서 천장 횟수·픽업 판정·운 퍼센타일을 계산한다. */
@Component
public class PityAnalyzer {

    private final Set<String> standardFiveStars;

    public PityAnalyzer(WarpLuckProperties properties) {
        this.standardFiveStars = Set.copyOf(properties.standardFiveStars());
    }

    /**
     * @param fullHistory false면 게임이 6개월 기록만 주기 때문에 첫 5성 전 구간의 시작 천장 횟수를 모른다고 보고,
     *                    그 구간을 운 계산에서 빼고 첫 픽업 판정도 UNKNOWN으로 둔다.
     */
    public PoolReport analyze(GachaPool pool, List<WarpRecord> records, boolean fullHistory) {
        List<WarpRecord> sorted = records.stream().sorted(WarpRecord.CHRONOLOGICAL).toList();
        BannerModel model = pool.model();

        List<FiveStarPull> fiveStars = new ArrayList<>();
        int pity = 0;
        int fourStars = 0;
        int excludedPulls = 0;
        boolean seenFiveStar = false;
        Boolean guaranteed = pool.hasFeatured() && fullHistory ? Boolean.FALSE : null;
        int played = 0;
        int won = 0;

        for (WarpRecord record : sorted) {
            pity++;
            if (record.rank() == 4) {
                fourStars++;
            }
            if (record.rank() != 5) {
                continue;
            }

            Outcome outcome = Outcome.NONE;
            if (pool.hasFeatured()) {
                if (standardFiveStars.contains(record.itemId())) {
                    // 픽뚫은 상태를 몰라도 확실하다: 확정 상태에서는 상시가 나올 수 없으므로
                    outcome = Outcome.LOST;
                    played++;
                    guaranteed = Boolean.TRUE;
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
                        round1(LuckCalculator.coinTopPercent(played, won, model.featuredRate())))
                : null;

        return new PoolReport(
                pool,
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
                round1(LuckCalculator.pityTopPercent(model, count, completedPulls, pulls)));
    }

    static double round1(double value) {
        return Math.round(value * 10.0) / 10.0;
    }
}
