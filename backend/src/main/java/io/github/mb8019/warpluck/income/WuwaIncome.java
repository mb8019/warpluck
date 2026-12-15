package io.github.mb8019.warpluck.income;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 명조 버전마다 모이는 별의 소리. 세 가지를 합친다:
 * <ul>
 * <li>게임 규칙: 일일 활약도 60, 주간 활약도 160, 역경의 탑·죽음의 노래와 바닷속 폐허 한 기수 800씩, 월정액 하루 90 + 살 때 300, 유료 패스 680 + 티켓 5장</li>
 * <li>공식 사이트 버전 업데이트 내용 안내의 글: 버전 기간, 점검 보상·문제 수정 보상 ({@link WuwaVersionNotice})</li>
 * <li>조사해 넣은 자료: 이벤트·스토리·업적·방송 코드 ({@link IncomeTable})</li>
 * </ul>
 * 숫자의 출처: 위키(wutheringwaves.fandom.com)의 Guidebook/Activity(일일 10×4 + 20, 주간 40 + 60 + 60), Tower of Adversity(심층 구역 75×8 + 50×4),
 * Whimpering Wastes(주기 보상 합계 800), Endstate Matrix(한 주기 400), Lunite Subscription, Pioneer Podcast(인사이더 채널 680 + 금빛 파도의 무늬 5),
 * 7일 출석 이벤트(2.2~3.5 버전 모두 금빛 파도의 무늬 5).
 * <p>
 * 역경의 탑·죽음의 노래와 바닷속 폐허는 기수 날짜가 공지에 글로 없어서, 기수가 4주라고 보고 한 주 몫(800 ÷ 4)을 주마다 센다 (어림).
 * 종말 매트릭스는 한 주기가 여러 버전에 걸치고 버전마다의 몫이 알려져 있지 않아서 주기 400을 네 버전으로 나눈 100을 어림으로 넣는다.
 */
public final class WuwaIncome {

    static final String GAME = "wuwa";
    static final int PULL_COST = 160;
    static final int DAILY = 60;
    static final int WEEKLY = 160;
    /** 하루 90 + 살 때 받는 300을 30일로 나눈 10 */
    static final int MONTHLY_PASS_PER_DAY = 100;
    static final int PASS_ASTRITE = 680;
    static final int PASS_TICKETS = 5;
    /** 역경의 탑·죽음의 노래와 바닷속 폐허 한 기수(4주) 800의 한 주 몫 */
    static final int CYCLE_PER_WEEK = 200;
    static final int MATRIX_PER_VERSION = 100;
    static final int LOGIN_TICKETS = 5;
    /** 공지가 없을 때 어림으로 쓰는 값 (지난 버전들이 늘 이랬다) */
    static final int USUAL_COMPENSATION = 600;
    /** 다음 버전의 길이 (어림) */
    static final Duration USUAL_VERSION = Duration.ofDays(42);
    /** 공지에 적힌 끝이 지난 뒤 새 버전 공지를 기다려 주는 시간 */
    static final Duration NOTICE_DELAY = Duration.ofHours(12);
    private static final IncomeReport.Reset RESET = new IncomeReport.Reset(8, 4, 1);
    private static final Map<String, String> ESTIMATE_LABELS = Map.of(
            "event", "버전 이벤트",
            "story", "새 스토리 (조수 임무·서브 임무)",
            "explore", "새 업적·홀로그램 전략",
            "gift", "예고 방송 코드·출석 선물");
    private static final List<IncomeReport.Level> LEVELS = List.of(
            new IncomeReport.Level("끝까지 (4주에 800)", CYCLE_PER_WEEK),
            new IncomeReport.Level("4분의 3 (4주에 600)", 150),
            new IncomeReport.Level("절반 (4주에 400)", 100),
            new IncomeReport.Level("안 해요", 0));

    private WuwaIncome() {
    }

    static IncomeReport report(WuwaNoticeService.Known known, IncomeTable table, Instant now) {
        List<IncomeReport.Version> versions = new ArrayList<>();
        if (!known.versions().isEmpty()) {
            GameVersion newest = known.versions().get(0);
            boolean estimatedEnd = newest.endsAt() == null || newest.estimatedEnd();
            Instant newestEnd = newest.endsAt() != null ? newest.endsAt() : newest.startsAt().plus(USUAL_VERSION);
            // 끝날 때가 지나도록 다음 버전 공지가 없으면 아직 그 버전인 것이다: 넉넉히 반나절(점검 뒤에 공지가 올라온다)을 기다린 뒤 한 주씩 미룬다.
            // 어림한 끝은 기다리지 않고 미룬다
            Instant grace = estimatedEnd ? newestEnd : newestEnd.plus(NOTICE_DELAY);
            if (!grace.isAfter(now)) {
                estimatedEnd = true;
                while (!newestEnd.isAfter(now)) {
                    newestEnd = newestEnd.plus(Duration.ofDays(7));
                }
            }
            // 아직 열리지 않은 다음 버전: 지금 버전이 끝나는 때부터 6주로 어림한다. 번호는 지난 흐름대로 적는다 (2.8 → 3.0, 3.8 → 4.0)
            int following = newest.number() % 100 >= 8 ? (newest.number() / 100 + 1) * 100 : newest.number() + 1;
            GameVersion next = new GameVersion(following, following / 100 + "." + following % 100, "", newestEnd, newestEnd.plus(USUAL_VERSION), true,
                    List.of());
            versions.add(version(next, true, true, table));
            versions.add(version(newest.withEnd(newestEnd, estimatedEnd), false, estimatedEnd, table));
            for (GameVersion version : known.versions().subList(1, known.versions().size())) {
                if (version.endsAt() != null) {
                    versions.add(version(version, false, false, table));
                }
            }
        }
        return new IncomeReport(GAME, "별의 소리", "금빛 파도의 무늬", PULL_COST, RESET, List.copyOf(versions), known.checkedAt(), known.stale());
    }

    private static IncomeReport.Version version(GameVersion version, boolean upcoming, boolean estimatedEnd, IncomeTable table) {
        IncomeTable.Entry entry = upcoming ? null : table.of(version.label());
        List<IncomeReport.Item> items = new ArrayList<>();
        items.add(item("routine-daily", "routine", "일일 활약도 보상", "daily", DAILY, 0, null, "fixed", false, null));
        items.add(item("routine-weekly", "routine", "주간 활약도 보상 (수많은 문의 환상 등)", "weekly", WEEKLY, 0, null, "fixed", false, null));
        items.add(new IncomeReport.Item("endgame-tower", "endgame", "역경의 탑", "weekly", CYCLE_PER_WEEK, 0, null, "estimate", false, null, null,
                "4주마다 새로 열려서 한 주 몫으로 나눠 셌어요", LEVELS));
        items.add(new IncomeReport.Item("endgame-wastes", "endgame", "죽음의 노래와 바닷속 폐허", "weekly", CYCLE_PER_WEEK, 0, null, "estimate", false, null, null,
                "4주마다 새로 열려서 한 주 몫으로 나눠 셌어요", LEVELS));
        items.add(item("endgame-matrix", "endgame", "종말 매트릭스", "once", MATRIX_PER_VERSION, 0, null, "estimate", false,
                "한 주기 400을 네 버전으로 나눈 어림이에요"));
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
            items.add(item("gift-compensation", "gift", "점검 보상·문제 수정 보상", "once", USUAL_COMPENSATION, 0, null, "estimate", false,
                    "지난 버전들은 300씩 두 번이었어요"));
        } else {
            for (int i = 0; i < version.rewards().size(); i++) {
                GameVersion.Reward reward = version.rewards().get(i);
                items.add(item("gift-compensation-" + (i + 1), "gift", reward.label(), "once", reward.amount(), 0, null, "fixed", false, null));
            }
        }
        items.add(item("gift-login", "gift", "7일 출석 이벤트", "once", 0, LOGIN_TICKETS, null, "estimate", false, "지난 버전들의 7일 출석은 늘 5장이었어요"));
        if (entry != null) {
            entry.items().stream().filter(item -> item.group().equals("gift")).forEach(items::add);
        } else {
            items.add(estimate("gift-usual", "gift", table.averages().get("gift"), table.size()));
        }
        items.add(item("paid-monthly", "paid", "달빛 관측 카드 (월정액)", "daily", MONTHLY_PASS_PER_DAY, 0, "monthly", "fixed", false,
                "하루 90에, 살 때 받는 300을 30일로 나눈 10을 더했어요"));
        items.add(item("paid-pass", "paid", "선약 방송국 유료 패스", "once", PASS_ASTRITE, PASS_TICKETS, "pass", "fixed", false,
                "레벨을 50까지 올렸을 때예요"));
        return new IncomeReport.Version(version.label(), version.name(), version.startsAt(), version.endsAt(), upcoming, estimatedEnd, entry != null,
                entry == null ? null : entry.asOf(), List.copyOf(items));
    }

    private static IncomeReport.Item estimate(String id, String group, int amount, int versions) {
        return item(id, group, ESTIMATE_LABELS.get(group), "once", amount, 0, null, "estimate", false, "지난 " + versions + "개 버전의 평균이에요");
    }

    private static IncomeReport.Item item(String id, String group, String label, String kind, int jade, int tickets, String paid, String basis,
            boolean optional, String note) {
        return new IncomeReport.Item(id, group, label, kind, jade, tickets, paid, basis, optional, null, null, note, List.of());
    }
}
