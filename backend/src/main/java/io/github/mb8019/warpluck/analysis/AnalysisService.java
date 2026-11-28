package io.github.mb8019.warpluck.analysis;

import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;

import io.github.mb8019.warpluck.gacha.GachaRecord;
import io.github.mb8019.warpluck.game.BannerType;
import io.github.mb8019.warpluck.game.Game;
import io.github.mb8019.warpluck.luck.LuckCalculator;
import io.github.mb8019.warpluck.luck.LuckCalculator.WeightedScore;

@Service
public class AnalysisService {

    private static final Pattern MONTH = Pattern.compile("\\d{4}-(0[1-9]|1[0-2])");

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
        // 달 → [뽑은 횟수, 최고 등급 수, 그 아래 등급 수], 달 → 배너별 횟수 (달 이름순 = 시간순)
        Map<String, int[]> monthCounts = new TreeMap<>();
        Map<String, Map<String, Integer>> monthBanners = new TreeMap<>();
        // 다음 달보다 뒤의 달은 잘못된 날짜로 본다 (가져온 파일에 엉뚱한 날짜가 있으면 달별 통계가 그 달까지 길게 늘어진다).
        // 게임 서버 시간은 UTC보다 하루까지 앞설 수 있어서 한 달의 여유를 둔다
        String lastMonth = YearMonth.now(ZoneOffset.UTC).plusMonths(1).toString();
        int analyzed = 0;
        for (BannerType banner : game.banners()) {
            List<GachaRecord> bannerRecords = records.stream()
                    .filter(record -> banner.recordTypes().contains(record.gachaType()))
                    .toList();
            analyzed += bannerRecords.size();
            pools.add(analyzer.analyze(game, banner, bannerRecords, fullHistory, gapIds));
            for (GachaRecord record : bannerRecords) {
                String month = monthOf(record.time());
                if (month == null || month.compareTo(lastMonth) > 0) {
                    continue;
                }
                int[] counts = monthCounts.computeIfAbsent(month, key -> new int[3]);
                counts[0]++;
                if (game.isTop(record.rank())) {
                    counts[1]++;
                } else if (game.isSecond(record.rank())) {
                    counts[2]++;
                }
                monthBanners.computeIfAbsent(month, key -> new LinkedHashMap<>()).merge(banner.key(), 1, Integer::sum);
            }
        }
        List<MonthStat> months = monthCounts.entrySet().stream()
                .map(entry -> new MonthStat(entry.getKey(), entry.getValue()[0], entry.getValue()[1], entry.getValue()[2],
                        Map.copyOf(monthBanners.get(entry.getKey()))))
                .toList();
        LuckScore overall = overallOf(pools);
        // 상시 배너는 픽업이 없어서 운의 결이 다르다: 상시를 뺀 종합도 따로 낸다
        LuckScore withoutStandard = overallOf(pools.stream().filter(pool -> !isStandard(game, pool)).toList());
        String uid = records.stream()
                .map(GachaRecord::uid)
                .filter(Objects::nonNull)
                .findFirst()
                .map(AnalysisService::maskUid)
                .orElse(null);
        return new AnalysisReport(game.slug(), uid, fullHistory, analyzed, List.copyOf(pools), overall, withoutStandard,
                summarize(game, pools, overall), months);
    }

    /** 기록 시각("2026-11-27 12:01:00")의 달("2026-11"). 모양이 다르면 null */
    static String monthOf(String time) {
        return time != null && time.length() >= 7 && MONTH.matcher(time).lookingAt() ? time.substring(0, 7) : null;
    }

    private static boolean isStandard(Game game, PoolReport pool) {
        return game.banners().stream().anyMatch(banner -> banner.key().equals(pool.banner()) && banner.standard());
    }

    /**
     * 배너마다 확률 구조가 달라서 횟수를 그냥 더하지 않고, 배너별 점수를 뽑은 횟수로 가중해 합친다.
     * 운 계산에 들어간 배너가 하나뿐이면 그 배너의 퍼센타일을 그대로 쓴다 (배너 카드와 종합이 같은 값이 되게).
     */
    private static LuckScore overallOf(List<PoolReport> pools) {
        return combine(pools.stream().map(PoolReport::luck).toList());
    }

    /** 여러 배너(또는 모집 스택)의 운을 하나로 합친다. 합칠 것이 없으면 null (null 항목은 건너뛴다) */
    public static LuckScore combine(List<LuckScore> lucks) {
        List<WeightedScore> scores = new ArrayList<>();
        LuckScore only = null;
        int count = 0;
        int completedPulls = 0;
        int pulls = 0;
        double expectedFiveStars = 0.0;
        for (LuckScore luck : lucks) {
            if (luck == null) {
                continue;
            }
            only = luck;
            // 표시용으로 반올림한 값(0.04 → 0.0)이 아니라 배너별로 계산해 둔 점수를 합친다
            scores.add(new WeightedScore(luck.score(), Math.sqrt(luck.pulls())));
            count += luck.fiveStarCount();
            completedPulls += luck.completedPulls();
            pulls += luck.pulls();
            expectedFiveStars += luck.pulls() / luck.expectedAveragePity();
        }
        if (scores.isEmpty()) {
            return null;
        }
        double topPercent = scores.size() == 1 ? only.rawTopPercent() : LuckCalculator.combinedTopPercent(scores);
        return new LuckScore(
                count,
                completedPulls,
                pulls,
                count == 0 ? null : PityAnalyzer.round1((double) completedPulls / count),
                // 배너마다 기대 평균이 달라서, 전체 횟수를 기대되는 5성 개수로 나눈다
                PityAnalyzer.round1(pulls / expectedFiveStars),
                PityAnalyzer.displayPercent(topPercent),
                topPercent,
                scores.size() == 1 ? only.score() : null);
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
        // 글자(코드 포인트) 단위로 잘라야 이모지 같은 문자가 반으로 쪼개지지 않는다.
        // AI 코멘트 입력 검증(@Size)은 UTF-16 길이로 세므로 그 길이도 40을 넘지 않게 한다
        int end = 0;
        while (end < name.length()) {
            int next = name.offsetByCodePoints(end, 1);
            if (next > 40) {
                break;
            }
            end = next;
        }
        return name.substring(0, end);
    }

    /** UID를 가린다: 앞 두 자리와 뒤 세 자리만 남긴다 (812345678 → 81****678) */
    public static String maskUid(String uid) {
        if (uid.length() <= 5) {
            return "*".repeat(uid.length());
        }
        return uid.substring(0, 2) + "*".repeat(uid.length() - 5) + uid.substring(uid.length() - 3);
    }
}
