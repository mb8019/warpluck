package io.github.mb8019.warpluck.income;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * 원신 한 버전 동안 새로 얻는 원석을 항목으로 만든다. 세 가지를 합친다:
 * 게임 규칙(일일 의뢰, 달마다 새로 열리는 나선 비경·현실 속 환상극, 버전마다 한 번인 지맥 제압전, 월정액·기행),
 * 공지에서 읽은 것(버전 기간, 점검 보상), 손으로 조사해 넣은 것({@link IncomeTable}: 이벤트·스토리·업적).
 * 날마다 받는 것은 횟수를 곱하지 않고 한 번 양만 준다. 화면이 버전 기간과 "오늘부터"에 맞춰 센다.
 */
final class GenshinIncome {

    static final String GAME = "genshin";
    static final int PULL_COST = 160;
    /** 의뢰 넷(10씩)과 모험가 길드 보상 20 */
    static final int DAILY = 60;
    /** 하루 90 + 살 때 받는 창세의 결정 300을 30일로 나눈 10 */
    static final int MONTHLY_PASS_PER_DAY = 100;
    static final int PASS_PRIMOGEMS = 680;
    static final int PASS_TICKETS = 4;
    /** 9~12층, 층마다 별 9개에 200 */
    static final int ABYSS = 800;
    /** 10막 800에 달빛 모드의 추가 막 200 */
    static final int THEATER = 1_000;
    /** 일반·상급·어려움 150씩. 그 위 단계에는 원석이 없다 */
    static final int STYGIAN = 450;
    static final int STARDUST_TICKETS = 5;
    static final int HOYOLAB_CHECK_IN = 60;
    static final int USUAL_COMPENSATION = 600;
    static final Duration USUAL_VERSION = Duration.ofDays(42);
    /** 서버 시간(아시아 서버, UTC+8) 4시에 날이 바뀐다 */
    private static final ZoneOffset SERVER = ZoneOffset.ofHours(8);
    private static final LocalTime RESET_TIME = LocalTime.of(4, 0);
    private static final IncomeReport.Reset RESET = new IncomeReport.Reset(8, 4, 1);
    private static final Map<String, String> ESTIMATE_LABELS = Map.of(
            "event", "버전 이벤트",
            "story", "새 스토리 (마신 임무·월드 임무)",
            "explore", "새 지역 탐사 보상·업적",
            "gift", "솜씨 시험·예고 방송 코드");
    private static final List<String> LEVEL_LABELS = List.of("끝까지", "거의 다", "절반쯤", "안 해요");
    private static final List<IncomeReport.Level> ABYSS_LEVELS = levels(ABYSS, 600, 400);
    private static final List<IncomeReport.Level> THEATER_LEVELS = levels(THEATER, 800, 440);

    private GenshinIncome() {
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
        return new IncomeReport(GAME, "원석", "뒤얽힌 인연", PULL_COST, RESET, List.copyOf(versions), known.checkedAt(), known.stale());
    }

    private static IncomeReport.Version version(GameVersion version, boolean upcoming, boolean estimatedEnd, IncomeTable table) {
        IncomeTable.Entry entry = upcoming ? null : table.of(version.label());
        List<IncomeReport.Item> items = new ArrayList<>();
        items.add(item("routine-daily", "routine", "일일 의뢰", "daily", DAILY, 0, null, "fixed", false, null, null, "의뢰 넷과 모험가 길드 보상이에요"));
        items.addAll(monthlyModes(version));
        // 지맥 제압전은 버전이 열리고 한 주 뒤 수요일(서버 시간 10시)에 열린다
        items.add(item("endgame-stygian", "endgame", "지맥 제압전", "once", STYGIAN, 0, null, "wiki", false,
                version.startsAt().plus(Duration.ofDays(7)).plus(Duration.ofHours(4)), null, "어려움 단계까지 깼을 때예요 (그 위 단계에는 원석이 없어요)"));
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
        items.add(item("paid-monthly", "paid", "공월 축복 (월정액)", "daily", MONTHLY_PASS_PER_DAY, 0, "monthly", "fixed", false, null, null,
                "하루 90에, 살 때 받는 300을 30일로 나눈 10을 더했어요"));
        items.add(item("paid-pass", "paid", "기행 유료 패스 (진주의 노래)", "once", PASS_PRIMOGEMS, PASS_TICKETS, "pass", "fixed", false, null, null,
                "레벨을 40까지 올렸을 때예요"));
        items.add(item("extra-stardust", "extra", "스타더스트 교환 (달마다 뒤얽힌 인연 5개)", "monthly", 0, STARDUST_TICKETS, null, "fixed", true, null, null,
                "뽑기로 모은 주인 없는 스타더스트가 한 달에 375개 들어요"));
        items.add(item("extra-hoyolab", "extra", "HoYoLAB 출석 체크", "monthly", HOYOLAB_CHECK_IN, 0, null, "wiki", true, null, null,
                "게임 밖(HoYoLAB)에서 날마다 눌러야 해요"));
        return new IncomeReport.Version(version.label(), version.name(), version.startsAt(), version.endsAt(), upcoming, estimatedEnd, entry != null,
                entry == null ? null : entry.asOf(), List.copyOf(items));
    }

    /** 이 버전 동안 새로 열리는 나선 비경(달마다 16일)과 현실 속 환상극(달마다 1일). 서버 시간 4시에 열린다 */
    private static List<IncomeReport.Item> monthlyModes(GameVersion version) {
        List<IncomeReport.Item> out = new ArrayList<>();
        LocalDate month = version.startsAt().atOffset(SERVER).toLocalDate().withDayOfMonth(1);
        // 버전 하나는 길어야 석 달에 걸친다: 넉넉히 다섯 달만 본다
        for (int i = 0; i < 5; i++, month = month.plusMonths(1)) {
            for (int day : new int[] { 1, 16 }) {
                Instant opens = month.withDayOfMonth(day).atTime(RESET_TIME).toInstant(SERVER);
                if (opens.isBefore(version.startsAt()) || !opens.isBefore(version.endsAt())) {
                    continue;
                }
                boolean abyss = day == 16;
                out.add(new IncomeReport.Item((abyss ? "endgame-abyss-" : "endgame-theater-") + opens.getEpochSecond(), "endgame",
                        (abyss ? "나선 비경" : "현실 속 환상극") + " (" + month.getMonthValue() + "월 " + day + "일)", "once", abyss ? ABYSS : THEATER, 0, null,
                        "fixed", false, opens, month.plusMonths(1).withDayOfMonth(day).atTime(RESET_TIME).toInstant(SERVER), abyss ? "9~12층의 별 보상이에요" : "달빛 모드까지 다 깼을 때 1,000이에요", abyss ? ABYSS_LEVELS : THEATER_LEVELS));
            }
        }
        out.sort(Comparator.comparing(IncomeReport.Item::startsAt));
        return out;
    }

    private static IncomeReport.Item estimate(String id, String group, int amount, int versions) {
        return item(id, group, ESTIMATE_LABELS.get(group), "once", amount, 0, null, "estimate", false, null, null, "지난 " + versions + "개 버전의 평균이에요");
    }

    private static IncomeReport.Item item(String id, String group, String label, String kind, int primogems, int tickets, String paid, String basis,
            boolean optional, Instant startsAt, Instant endsAt, String note) {
        return new IncomeReport.Item(id, group, label, kind, primogems, tickets, paid, basis, optional, startsAt, endsAt, note, List.of());
    }
}
