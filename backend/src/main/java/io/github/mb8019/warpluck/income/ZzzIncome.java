package io.github.mb8019.warpluck.income;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * 젠레스 존 제로 한 버전 동안 새로 얻는 폴리크롬을 항목으로 만든다. 세 가지를 합친다:
 * 게임 규칙(일일 활약도, 주간 리두, 현상금 의뢰, 2주마다 새로 열리는 시유 방어전 격변 구간·위험한 강습전, 월정액·리두 펀드),
 * 공지에서 읽은 것(버전 기간, 점검 보상), 손으로 조사해 넣은 것({@link IncomeTable}: 이벤트·스토리·업적).
 * 날마다·주마다 받는 것은 횟수를 곱하지 않고 한 번 양만 준다. 화면이 버전 기간과 "오늘부터"에 맞춰 센다.
 */
final class ZzzIncome {

    static final String GAME = "zzz";
    static final int PULL_COST = 160;
    /** 활약도 100·200·300·400에 10·10·20·20 */
    static final int DAILY = 60;
    /** 주간 리두 점수 200·400·600·800에 15씩 */
    static final int RIDU_WEEKLY = 60;
    /** 제로 공동(잃어버린 땅) 현상금 의뢰 넷에 40씩 */
    static final int BOUNTY = 160;
    /** 하루 90 + 살 때 받는 모노크롬 300을 30일로 나눈 10 */
    static final int MONTHLY_PASS_PER_DAY = 100;
    /** 성장 플랜: 살 때 680, 레벨을 올리며 800 */
    static final int PASS = 1_480;
    /** 격변 구간을 모두 S로 깼을 때 (모두 A면 520, 모두 B면 260) */
    static final int SHIYU = 780;
    /** 별 여섯 개에 50씩 */
    static final int ASSAULT = 300;
    /** 버전마다 있는 7일 출석 「신규 프로그램」의 기밀 마스터 테이프 */
    static final int PROGRAM_TICKETS = 10;
    static final int SIGNAL_SHOP_TICKETS = 5;
    static final int USUAL_COMPENSATION = 600;
    static final Duration USUAL_VERSION = Duration.ofDays(42);
    private static final Duration CYCLE = Duration.ofDays(14);
    /** 서버 시간(아시아 서버, UTC+8) 4시에 날이 바뀐다 */
    private static final ZoneOffset SERVER = ZoneOffset.ofHours(8);
    /** 격변 구간과 강습전은 2주마다 금요일 4시에 번갈아 새로 열린다 (위키의 기수 날짜: 격변 구간 2026-09-18, 강습전 2026-09-11부터 2주마다) */
    private static final Instant SHIYU_ANCHOR = OffsetDateTime.of(LocalDate.of(2026, 9, 18), LocalTime.of(4, 0), SERVER).toInstant();
    private static final Instant ASSAULT_ANCHOR = OffsetDateTime.of(LocalDate.of(2026, 9, 11), LocalTime.of(4, 0), SERVER).toInstant();
    private static final IncomeReport.Reset RESET = new IncomeReport.Reset(8, 4, 1);
    private static final Map<String, String> ESTIMATE_LABELS = Map.of(
            "event", "버전 이벤트",
            "story", "새 스토리 (메인 스토리·의뢰)",
            "explore", "새 업적",
            "gift", "에이전트 체험·리딤코드");
    private static final List<String> LEVEL_LABELS = List.of("끝까지", "거의 다", "절반쯤", "안 해요");
    private static final List<IncomeReport.Level> SHIYU_LEVELS = levels(SHIYU, 520, 260);
    private static final List<IncomeReport.Level> ASSAULT_LEVELS = levels(ASSAULT, 200, 150);

    private ZzzIncome() {
    }

    private static List<IncomeReport.Level> levels(int all, int most, int half) {
        return List.of(new IncomeReport.Level(LEVEL_LABELS.get(0), all), new IncomeReport.Level(LEVEL_LABELS.get(1), most),
                new IncomeReport.Level(LEVEL_LABELS.get(2), half), new IncomeReport.Level(LEVEL_LABELS.get(3), 0));
    }

    static IncomeReport report(KnownVersions known, IncomeTable table, Instant now) {
        List<IncomeReport.Version> versions = new ArrayList<>();
        // 다음 버전의 번호는 지난 흐름대로 적는다 (N.8 다음은 (N+1).0)
        KnownVersions.Timeline timeline = known.timeline(now, USUAL_VERSION, number -> number % 100 >= 8 ? (number / 100 + 1) * 100 : number + 1);
        if (timeline != null) {
            versions.add(version(timeline.next(), true, true, table));
            versions.add(version(timeline.newest(), false, timeline.newest().estimatedEnd(), table));
            timeline.past().forEach(version -> versions.add(version(version, false, false, table)));
        }
        return new IncomeReport(GAME, "폴리크롬", "기밀 마스터 테이프", PULL_COST, RESET, List.copyOf(versions), known.checkedAt(), known.stale());
    }

    private static IncomeReport.Version version(GameVersion version, boolean upcoming, boolean estimatedEnd, IncomeTable table) {
        IncomeTable.Entry entry = upcoming ? null : table.of(version.label());
        List<IncomeReport.Item> items = new ArrayList<>();
        items.add(item("routine-daily", "routine", "일일 활약도", "daily", DAILY, 0, null, "fixed", false, null, null, "활약도를 400까지 채웠을 때예요"));
        items.add(item("routine-weekly", "routine", "주간 리두", "weekly", RIDU_WEEKLY, 0, null, "fixed", false, null, null, "점수를 800까지 채웠을 때예요"));
        items.add(item("routine-bounty", "routine", "현상금 의뢰 (제로 공동)", "weekly", BOUNTY, 0, null, "fixed", false, null, null, "의뢰 넷을 다 했을 때예요"));
        items.addAll(cycles(version));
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
            items.add(item("gift-compensation", "gift", "서버 점검·문제 수정 보상", "once", USUAL_COMPENSATION, 0, null, "estimate", false, null, null,
                    "지난 버전들은 300씩 두 번이었어요"));
        } else {
            for (int i = 0; i < version.rewards().size(); i++) {
                GameVersion.Reward reward = version.rewards().get(i);
                items.add(item("gift-compensation-" + (i + 1), "gift", reward.label(), "once", reward.amount(), 0, null, "fixed", false, null, null, null));
            }
        }
        if (entry != null) {
            entry.items().stream().filter(item -> item.group().equals("gift")).forEach(items::add);
        } else {
            items.add(estimate("gift-usual", "gift", table.averages().get("gift"), table.size()));
        }
        items.add(item("gift-program", "gift", "신규 프로그램 (7일 출석)", "once", 0, PROGRAM_TICKETS, null, "wiki", false, null, null,
                "버전마다 기밀 마스터 테이프 10장을 줬어요"));
        items.add(item("paid-monthly", "paid", "로프넷 회원 (월정액)", "daily", MONTHLY_PASS_PER_DAY, 0, "monthly", "fixed", false, null, null,
                "하루 90에, 살 때 받는 300을 30일로 나눈 10을 더했어요"));
        items.add(item("paid-pass", "paid", "리두 펀드 성장 플랜 (유료 패스)", "once", PASS, 0, "pass", "wiki", false, null, null,
                "살 때 680, 레벨을 끝까지 올리면 800을 더 받아요"));
        items.add(item("extra-signal", "extra", "신호 상점 (달마다 기밀 마스터 테이프 5장)", "monthly", 0, SIGNAL_SHOP_TICKETS, null, "wiki", true, null, null,
                "뽑기로 모은 잔향 신호가 한 달에 450개 들어요"));
        return new IncomeReport.Version(version.label(), version.name(), version.startsAt(), version.endsAt(), upcoming, estimatedEnd, entry != null,
                entry == null ? null : entry.asOf(), List.copyOf(items));
    }

    /** 이 버전 동안 새로 열리는 시유 방어전 격변 구간과 위험한 강습전 (2주마다). 다음 기수가 열리면 끝난다 */
    private static List<IncomeReport.Item> cycles(GameVersion version) {
        List<IncomeReport.Item> out = new ArrayList<>();
        for (boolean shiyu : new boolean[] { true, false }) {
            Instant anchor = shiyu ? SHIYU_ANCHOR : ASSAULT_ANCHOR;
            long passed = Math.floorDiv(Duration.between(anchor, version.startsAt()).getSeconds(), CYCLE.getSeconds());
            // 버전 하나는 길어야 열 주: 넉넉히 여덟 기수만 본다
            boolean first = true;
            for (long i = passed; i < passed + 8; i++) {
                Instant opens = anchor.plus(CYCLE.multipliedBy(i));
                if (opens.isBefore(version.startsAt()) || !opens.isBefore(version.endsAt())) {
                    continue;
                }
                Instant closes = opens.plus(CYCLE);
                // 공지: "N.N 버전 제1기 「위험한 강습전」 업데이트 시간은 (업데이트 날)". 버전의 첫 강습전은 업데이트와 함께 열린다
                if (!shiyu && first) {
                    opens = version.startsAt();
                }
                first = false;
                LocalDate day = opens.atOffset(SERVER).toLocalDate();
                out.add(new IncomeReport.Item((shiyu ? "endgame-shiyu-" : "endgame-assault-") + opens.getEpochSecond(), "endgame",
                        (shiyu ? "시유 방어전 격변 구간" : "위험한 강습전") + " (" + day.getMonthValue() + "월 " + day.getDayOfMonth() + "일)", "once",
                        shiyu ? SHIYU : ASSAULT, 0, null, "wiki", false, opens, closes,
                        shiyu ? "모두 S로 깼을 때 780이에요 (모두 A면 520, 모두 B면 260)" : "별 여섯 개를 다 모았을 때 300이에요", shiyu ? SHIYU_LEVELS : ASSAULT_LEVELS));
            }
        }
        out.sort(Comparator.comparing(IncomeReport.Item::startsAt));
        return out;
    }

    private static IncomeReport.Item estimate(String id, String group, int amount, int versions) {
        return item(id, group, ESTIMATE_LABELS.get(group), "once", amount, 0, null, "estimate", false, null, null, "지난 " + versions + "개 버전의 평균이에요");
    }

    private static IncomeReport.Item item(String id, String group, String label, String kind, int polychromes, int tickets, String paid, String basis,
            boolean optional, Instant startsAt, Instant endsAt, String note) {
        return new IncomeReport.Item(id, group, label, kind, polychromes, tickets, paid, basis, optional, startsAt, endsAt, note, List.of());
    }
}
