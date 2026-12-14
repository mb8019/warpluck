package io.github.mb8019.warpluck.income;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import io.github.mb8019.warpluck.endgame.EndgameSchedule;
import io.github.mb8019.warpluck.endgame.EndgameService;
import io.github.mb8019.warpluck.endgame.StarRailVersion;

/**
 * 스타레일 버전마다 모이는 성옥. 세 가지를 합친다:
 * <ul>
 * <li>게임 규칙 (fixed): 일일 훈련 60, 주간 점수 보상 225, 고난이도 한 기수 800(+100), 월정액 하루 90 + 살 때 300, 유료 패스 680 + 티켓 4장</li>
 * <li>공식 버전 업데이트 안내의 글 (fixed): 버전 기간, 서버 점검·문제수정 보상, 출석 티켓, 고난이도 기수 날짜</li>
 * <li>조사해 넣은 자료 (wiki·estimate): 이벤트·스토리·탐사·업적·캐릭터 체험·방송 코드 ({@link IncomeTable})</li>
 * </ul>
 * 조사한 자료가 없는 버전(막 열린 버전, 아직 열리지 않은 다음 버전)은 조사한 버전들의 평균을 어림으로 넣는다.
 * 숫자의 출처: 위키(honkai-star-rail.fandom.com)의 Daily Training Activity, Simulated Universe·Currency Wars(주간 점수 120 + 105),
 * Forgotten Hall/Rewards·Pure Fiction/Rewards·Apocalyptic Shadow/Rewards(별 12단계 60×8 + 80×4, 4.3부터 추가 보상 100),
 * Express Supply Pass, Nameless Honor, Embers Exchange, Honkai: Star Rail Daily Check-In.
 */
public final class StarRailIncome {

    static final String GAME = "starrail";
    static final int PULL_COST = 160;
    static final int DAILY = 60;
    static final int WEEKLY = 225;
    /** 하루 90 + 살 때 받는 300을 30일로 나눈 10 */
    static final int MONTHLY_PASS_PER_DAY = 100;
    static final int PASS_JADE = 680;
    static final int PASS_TICKETS = 4;
    static final int EMBER_TICKETS = 5;
    static final int HOYOLAB_CHECK_IN = 60;
    static final int SEASON_STARS = 800;
    static final int SEASON_BONUS = 100;
    static final int SEASON_HALF = 360;
    /** 공지가 없을 때 어림으로 쓰는 값 (지난 버전들이 늘 이랬다) */
    static final int USUAL_COMPENSATION = 600;
    static final int USUAL_LOGIN_TICKETS = 10;
    static final int USUAL_CODES = 300;
    /** 다음 버전의 길이와 고난이도 한 기수의 길이 (어림) */
    static final Duration USUAL_VERSION = Duration.ofDays(42);
    static final Duration SEASON = Duration.ofDays(42);
    private static final IncomeReport.Reset RESET = new IncomeReport.Reset(8, 4, 1);
    private static final List<String> SEASON_MODES = List.of("moc", "pf", "as");
    private static final Map<String, String> ESTIMATE_LABELS = Map.of(
            "event", "버전 이벤트",
            "story", "새 스토리 (개척 임무·모험 임무)",
            "explore", "새 지역 탐사·업적",
            "gift", "캐릭터 체험·예고 방송 코드");

    private StarRailIncome() {
    }

    static IncomeReport report(EndgameService.Versions known, IncomeTable table) {
        List<IncomeReport.Version> versions = new ArrayList<>();
        List<StarRailVersion> usable = known.versions().stream().filter(version -> version.endsAt() != null || known.versions().indexOf(version) == 0)
                .toList();
        if (!usable.isEmpty()) {
            StarRailVersion newest = usable.get(0);
            Instant newestEnd = newest.endsAt() != null ? newest.endsAt() : newest.startsAt().plus(USUAL_VERSION);
            // 끝나는 때를 어림했는데 그때가 지나도록 다음 버전 공지가 없으면, 아직 그 버전인 것이다: 한 주씩 미룬다
            while (newest.endsAt() == null && known.checkedAt() != null && !newestEnd.isAfter(known.checkedAt())) {
                newestEnd = newestEnd.plus(Duration.ofDays(7));
            }
            // 아직 열리지 않은 다음 버전: 지금 버전이 끝나는 때부터 6주로 어림한다.
            // 이름이 공지에 아직 안 보이면 번호를 하나 올려 적는다 (4.7 → 4.8. 화면에 "예상"이라고 붙는다)
            int following = newest.number() + 1;
            StarRailVersion next = new StarRailVersion(following, known.nextLabel() == null ? following / 100 + "." + following % 100 : known.nextLabel(), "", newestEnd,
                    newestEnd.plus(USUAL_VERSION), List.of(), 0);
            versions.add(version(next, true, true, known.seasons(), table));
            for (StarRailVersion version : usable) {
                boolean estimatedEnd = version.endsAt() == null;
                versions.add(version(estimatedEnd ? version.withEnd(newestEnd) : version, false, estimatedEnd, known.seasons(), table));
            }
        }
        return new IncomeReport(GAME, "성옥", "별의 궤도 전용티켓", PULL_COST, RESET, List.copyOf(versions), known.checkedAt(), known.stale());
    }

    private static IncomeReport.Version version(StarRailVersion version, boolean upcoming, boolean estimatedEnd, List<EndgameSchedule.Season> seasons,
            IncomeTable table) {
        IncomeTable.Entry entry = upcoming ? null : table.of(version.label());
        List<IncomeReport.Item> items = new ArrayList<>();
        items.add(item("routine-daily", "routine", "일일 훈련", "daily", DAILY, 0, null, "fixed", false, null, null, null));
        items.add(item("routine-weekly", "routine", "주간 점수 보상 (차분화 우주·화폐 전쟁)", "weekly", WEEKLY, 0, null, "fixed", false, null, null,
                "균형 레벨 6일 때예요"));
        items.addAll(seasonItems(version, seasons));
        if (entry != null) {
            entry.items().stream().filter(item -> !item.group().equals("gift")).forEach(items::add);
        } else {
            Map<String, Integer> averages = table.averages();
            for (String group : List.of("event", "story", "explore")) {
                items.add(estimate(group + "-usual", group, averages.get(group), table.size()));
            }
        }
        // 공지에 글로 적힌 보상 (아직 공지가 없는 버전은 늘 주던 만큼을 어림으로)
        if (version.rewards().isEmpty()) {
            items.add(item("gift-compensation", "gift", "서버 점검·문제수정 보상", "once", USUAL_COMPENSATION, 0, null, "estimate", false, null, null,
                    "지난 버전들은 300씩 두 번이었어요"));
        } else {
            for (int i = 0; i < version.rewards().size(); i++) {
                StarRailVersion.Reward reward = version.rewards().get(i);
                items.add(item("gift-compensation-" + (i + 1), "gift", reward.label(), "once", reward.jade(), 0, null, "fixed", false, null, null, null));
            }
        }
        if (version.loginTickets() > 0) {
            items.add(item("gift-login", "gift", "출석 이벤트 (7일 출석)", "once", 0, version.loginTickets(), null, "fixed", false, null, null, null));
        } else {
            items.add(item("gift-login", "gift", "출석 이벤트 (7일 출석)", "once", 0, USUAL_LOGIN_TICKETS, null, "estimate", false, null, null,
                    "버전마다 10장이었어요"));
        }
        if (entry != null) {
            entry.items().stream().filter(item -> item.group().equals("gift")).forEach(items::add);
        } else {
            items.add(estimate("gift-usual", "gift", table.averages().get("gift"), table.size()));
        }
        items.add(item("paid-monthly", "paid", "열차 보급 허가증 (월정액)", "daily", MONTHLY_PASS_PER_DAY, 0, "monthly", "fixed", false, null, null,
                "하루 90에, 살 때 받는 300을 30일로 나눈 10을 더했어요"));
        items.add(item("paid-pass", "paid", "무명의 공훈 유료 패스", "once", PASS_JADE, PASS_TICKETS, "pass", "fixed", false, null, null,
                "레벨을 끝까지 올렸을 때예요"));
        items.add(item("extra-embers", "extra", "잔화 교환 (달마다 전용티켓 5장)", "monthly", 0, EMBER_TICKETS, null, "fixed", true, null, null,
                "뽑기로 모은 꺼지지 않은 잔화가 한 달에 450개 들어요"));
        items.add(item("extra-hoyolab", "extra", "HoYoLAB 출석 체크", "monthly", HOYOLAB_CHECK_IN, 0, null, "wiki", true, null, null,
                "게임 밖(HoYoLAB)에서 날마다 눌러야 해요"));
        return new IncomeReport.Version(version.label(), version.name(), version.startsAt(), version.endsAt(), upcoming, estimatedEnd, entry != null,
                entry == null ? null : entry.asOf(), List.copyOf(items));
    }

    /**
     * 그 버전 동안 열리는 고난이도 기수 (혼돈의 기억·허구 이야기·종말의 환영. 이상 중재는 성옥을 주지 않는다).
     * 공지에 아직 없는 기수는 같은 콘텐츠의 앞 기수가 끝나는 때에 열려 6주 간다고 어림한다
     */
    private static List<IncomeReport.Item> seasonItems(StarRailVersion version, List<EndgameSchedule.Season> seasons) {
        List<IncomeReport.Level> levels = List.of(
                new IncomeReport.Level("별 전부 + 추가 보상", SEASON_STARS + SEASON_BONUS),
                new IncomeReport.Level("별 전부", SEASON_STARS),
                new IncomeReport.Level("별 절반", SEASON_HALF),
                new IncomeReport.Level("안 해요", 0));
        record Opening(String mode, String title, String name, Instant startsAt, Instant endsAt, boolean projected) {
        }
        List<Opening> openings = new ArrayList<>();
        for (String mode : SEASON_MODES) {
            List<EndgameSchedule.Season> ofMode = seasons.stream().filter(season -> season.mode().equals(mode) && season.endsAt() != null)
                    .sorted(Comparator.comparing(EndgameSchedule.Season::startsAt)).toList();
            for (EndgameSchedule.Season season : ofMode) {
                openings.add(new Opening(mode, season.title(), season.name(), season.startsAt(), season.endsAt(), false));
            }
            if (!ofMode.isEmpty()) {
                EndgameSchedule.Season last = ofMode.get(ofMode.size() - 1);
                Instant start = last.endsAt();
                // 버전 하나에 같은 콘텐츠가 많아야 두 번 열린다: 넉넉히 네 번까지만 이어 본다
                for (int i = 0; i < 4 && start.isBefore(version.endsAt()); i++) {
                    openings.add(new Opening(mode, last.title(), "", start, start.plus(SEASON), true));
                    start = start.plus(SEASON);
                }
            }
        }
        List<IncomeReport.Item> out = new ArrayList<>();
        openings.stream()
                .filter(opening -> !opening.startsAt().isBefore(version.startsAt()) && opening.startsAt().isBefore(version.endsAt()))
                .sorted(Comparator.comparing(Opening::startsAt).thenComparing(Opening::mode))
                .forEach(opening -> out.add(new IncomeReport.Item(
                        "endgame-" + opening.mode() + "-" + opening.startsAt().getEpochSecond(), "endgame",
                        opening.projected() ? opening.title() + " (다음 기수)" : opening.title() + " · " + opening.name(), "once", SEASON_STARS, 0, null,
                        opening.projected() ? "estimate" : "fixed", false, opening.startsAt(), opening.endsAt(),
                        opening.projected() ? "날짜는 지난 기수에 이어서 6주로 어림했어요" : null, levels)));
        return out;
    }

    private static IncomeReport.Item estimate(String id, String group, int jade, int versions) {
        return item(id, group, ESTIMATE_LABELS.get(group), "once", jade, 0, null, "estimate", false, null, null,
                "지난 " + versions + "개 버전의 평균이에요");
    }

    private static IncomeReport.Item item(String id, String group, String label, String kind, int jade, int tickets, String paid, String basis,
            boolean optional, Instant startsAt, Instant endsAt, String note) {
        return new IncomeReport.Item(id, group, label, kind, jade, tickets, paid, basis, optional, startsAt, endsAt, note, List.of());
    }
}
