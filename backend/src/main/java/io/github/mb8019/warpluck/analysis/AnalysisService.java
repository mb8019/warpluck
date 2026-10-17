package io.github.mb8019.warpluck.analysis;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.springframework.stereotype.Service;

import io.github.mb8019.warpluck.luck.LuckCalculator;
import io.github.mb8019.warpluck.luck.LuckCalculator.WeightedPercentile;
import io.github.mb8019.warpluck.warp.GachaPool;
import io.github.mb8019.warpluck.warp.WarpRecord;

@Service
public class AnalysisService {

    private final PityAnalyzer analyzer;

    public AnalysisService(PityAnalyzer analyzer) {
        this.analyzer = analyzer;
    }

    /** gacha_type으로 배너 종류를 나눈다. 아직 지원하지 않는 배너(콜라보 등)는 무시한다. */
    public static Map<GachaPool, List<WarpRecord>> groupByPool(Collection<WarpRecord> records) {
        Map<GachaPool, List<WarpRecord>> byPool = new EnumMap<>(GachaPool.class);
        for (WarpRecord record : records) {
            GachaPool.fromGachaType(record.gachaType())
                    .ifPresent(pool -> byPool.computeIfAbsent(pool, key -> new ArrayList<>()).add(record));
        }
        return byPool;
    }

    public AnalysisReport analyze(Map<GachaPool, List<WarpRecord>> recordsByPool, boolean fullHistory) {
        List<PoolReport> pools = new ArrayList<>();
        for (GachaPool pool : GachaPool.values()) {
            pools.add(analyzer.analyze(pool, recordsByPool.getOrDefault(pool, List.of()), fullHistory));
        }
        LuckScore overall = overallOf(pools);
        String uid = recordsByPool.values().stream()
                .flatMap(List::stream)
                .map(WarpRecord::uid)
                .filter(Objects::nonNull)
                .findFirst()
                .map(AnalysisService::maskUid)
                .orElse(null);
        return new AnalysisReport(uid, fullHistory, List.copyOf(pools), overall, summarize(pools, overall));
    }

    /** 배너마다 확률 구조가 달라서 횟수를 그냥 더하지 않고, 배너별 퍼센타일을 뽑은 횟수로 가중해 합친다. */
    private static LuckScore overallOf(List<PoolReport> pools) {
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
            // 표시용으로 반올림한 값(0.04 → 0.0)을 합치면 극단값이 왜곡되므로 정수 입력으로 다시 계산한다
            double topPercent = LuckCalculator.pityTopPercent(
                    report.pool().model(), luck.fiveStarCount(), luck.completedPulls(), luck.pulls());
            percentiles.add(new WeightedPercentile(topPercent, Math.sqrt(luck.pulls())));
            count += luck.fiveStarCount();
            completedPulls += luck.completedPulls();
            pulls += luck.pulls();
            expectedFiveStars += luck.pulls() / luck.expectedAveragePity();
        }
        if (percentiles.isEmpty()) {
            return null;
        }
        return new LuckScore(
                count,
                completedPulls,
                pulls,
                count == 0 ? null : PityAnalyzer.round1((double) completedPulls / count),
                // 배너마다 기대 평균이 달라서, 전체 횟수를 기대되는 5성 개수로 나눈다
                PityAnalyzer.round1(pulls / expectedFiveStars),
                PityAnalyzer.round1(LuckCalculator.combinedTopPercent(percentiles)));
    }

    private static LuckSummary summarize(List<PoolReport> pools, LuckScore overall) {
        List<LuckSummary.PoolSummary> summaries = pools.stream()
                .filter(report -> report.pool().scored() && report.totalPulls() > 0)
                .map(AnalysisService::summarize)
                .toList();
        return new LuckSummary(overall == null ? null : overall.topPercent(), summaries);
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
