package io.github.mb8019.warpluck.analysis;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.springframework.stereotype.Service;

import io.github.mb8019.warpluck.gacha.GachaRecord;
import io.github.mb8019.warpluck.game.BannerType;
import io.github.mb8019.warpluck.game.Game;
import io.github.mb8019.warpluck.luck.LuckCalculator;
import io.github.mb8019.warpluck.luck.LuckCalculator.WeightedPercentile;

@Service
public class AnalysisService {

    private final PityAnalyzer analyzer;

    public AnalysisService(PityAnalyzer analyzer) {
        this.analyzer = analyzer;
    }

    /** 배너 묶음별로 나눠 분석한다. 아직 지원하지 않는 배너(콜라보 등)의 기록은 무시한다. */
    public AnalysisReport analyze(Game game, Collection<GachaRecord> records, boolean fullHistory) {
        return analyze(game, records, fullHistory, Set.of());
    }

    /** @param gapIds 바로 앞의 기록이 빠졌을 수 있는 기록 id (저장된 기록과 새 기록 사이가 끊긴 곳) */
    public AnalysisReport analyze(Game game, Collection<GachaRecord> records, boolean fullHistory, Set<String> gapIds) {
        List<PoolReport> pools = new ArrayList<>();
        int analyzed = 0;
        for (BannerType banner : game.banners()) {
            List<GachaRecord> bannerRecords = records.stream()
                    .filter(record -> banner.recordTypes().contains(record.gachaType()))
                    .toList();
            analyzed += bannerRecords.size();
            pools.add(analyzer.analyze(game, banner, bannerRecords, fullHistory, gapIds));
        }
        LuckScore overall = overallOf(game, pools);
        String uid = records.stream()
                .map(GachaRecord::uid)
                .filter(Objects::nonNull)
                .findFirst()
                .map(AnalysisService::maskUid)
                .orElse(null);
        return new AnalysisReport(game.slug(), uid, fullHistory, analyzed, List.copyOf(pools), overall,
                summarize(game, pools, overall));
    }

    /** 배너마다 확률 구조가 달라서 횟수를 그냥 더하지 않고, 배너별 퍼센타일을 뽑은 횟수로 가중해 합친다. */
    private static LuckScore overallOf(Game game, List<PoolReport> pools) {
        List<WeightedPercentile> percentiles = new ArrayList<>();
        int count = 0;
        int completedPulls = 0;
        int pulls = 0;
        double expectedFiveStars = 0.0;
        for (PoolReport report : pools) {
            LuckScore luck = report.luck();
            if (luck == null) {
                continue;
            }
            // 표시용으로 반올림한 값(0.04 → 0.0)을 합치면 극단값이 왜곡되므로 반올림 전 값으로 합친다
            percentiles.add(new WeightedPercentile(luck.rawTopPercent(), Math.sqrt(luck.pulls())));
            count += luck.fiveStarCount();
            completedPulls += luck.completedPulls();
            pulls += luck.pulls();
            expectedFiveStars += luck.pulls() / luck.expectedAveragePity();
        }
        if (percentiles.isEmpty()) {
            return null;
        }
        double topPercent = LuckCalculator.combinedTopPercent(percentiles);
        return new LuckScore(
                count,
                completedPulls,
                pulls,
                count == 0 ? null : PityAnalyzer.round1((double) completedPulls / count),
                // 배너마다 기대 평균이 달라서, 전체 횟수를 기대되는 5성 개수로 나눈다
                PityAnalyzer.round1(pulls / expectedFiveStars),
                PityAnalyzer.displayPercent(topPercent),
                topPercent);
    }

    private static LuckSummary summarize(Game game, List<PoolReport> pools, LuckScore overall) {
        List<LuckSummary.PoolSummary> summaries = pools.stream()
                .filter(report -> report.luck() != null || report.totalPulls() > 0 && report.fiftyFifty() != null)
                .map(AnalysisService::summarize)
                .toList();
        return new LuckSummary(game.label(), game.pullTerm(), game.topRarityLabel(),
                overall == null ? null : overall.topPercent(), summaries);
    }

    private static LuckSummary.PoolSummary summarize(PoolReport report) {
        List<FiveStarPull> counted = report.fiveStars().stream().filter(FiveStarPull::counted).toList();
        LuckSummary.Highlight luckiest = counted.stream()
                .min(Comparator.comparingInt(FiveStarPull::pity))
                .map(pull -> new LuckSummary.Highlight(truncate(pull.name()), pull.pity()))
                .orElse(null);
        LuckSummary.Highlight unluckiest = counted.stream()
                .max(Comparator.comparingInt(FiveStarPull::pity))
                .map(pull -> new LuckSummary.Highlight(truncate(pull.name()), pull.pity()))
                .orElse(null);
        FiftyFifty fiftyFifty = report.fiftyFifty();
        return new LuckSummary.PoolSummary(
                report.label(),
                report.totalPulls(),
                report.fiveStars().size(),
                Math.min(report.currentPity(), report.hardPity()),
                report.guaranteed(),
                report.luck() == null ? null : report.luck().averagePity(),
                report.luck() == null ? null : report.luck().expectedAveragePity(),
                report.luck() == null ? null : report.luck().topPercent(),
                fiftyFifty == null ? null
                        : new LuckSummary.FiftyFiftySummary(fiftyFifty.played(), fiftyFifty.won(), fiftyFifty.topPercent()),
                luckiest,
                unluckiest);
    }

    private static String truncate(String name) {
        if (name == null || name.isBlank()) {
            return "이름 없음";
        }
        return name.length() <= 40 ? name : name.substring(0, 40);
    }

    static String maskUid(String uid) {
        if (uid.length() <= 5) {
            return "*".repeat(uid.length());
        }
        return uid.substring(0, 2) + "*".repeat(uid.length() - 5) + uid.substring(uid.length() - 3);
    }
}
