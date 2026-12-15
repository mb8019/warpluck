package io.github.mb8019.warpluck.income;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

class ZzzIncomeTest {

    private static final IncomeTable TABLE = IncomeTable.load("zzz");
    /** 3.4: 2026/12/02 06:00 ~ 2027/01/13 06:00 (UTC+8) */
    private static final Instant START_34 = Instant.parse("2026-12-01T22:00:00Z");
    private static final Instant END_34 = Instant.parse("2027-01-12T22:00:00Z");
    private static final Instant START_33 = Instant.parse("2026-10-20T22:00:00Z");
    private static final Instant NOW = Instant.parse("2026-12-15T02:00:00Z");
    private static final List<GameVersion.Reward> REWARDS = List.of(new GameVersion.Reward("서버 점검 업데이트 보상", 300),
            new GameVersion.Reward("문제 수정 보상", 300));

    private static IncomeReport report() {
        return ZzzIncome.report(new KnownVersions(List.of(new GameVersion(304, "3.4", "긴 나날의 끝자락", START_34, END_34, false, REWARDS),
                new GameVersion(303, "3.3", "다시 하늘을 향해", START_33, START_34, false, REWARDS)), NOW, false), TABLE, NOW);
    }

    private static IncomeReport.Item item(IncomeReport.Version version, String id) {
        return version.items().stream().filter(candidate -> candidate.id().equals(id)).findFirst().orElseThrow();
    }

    private static List<String> labels(IncomeReport.Version version, String group) {
        return version.items().stream().filter(candidate -> candidate.group().equals(group)).map(IncomeReport.Item::label).toList();
    }

    @Test
    void theDataFileLoadsAndLeavesTheOneOffGiftsOutOfTheAverages() {
        assertThat(TABLE.size()).isEqualTo(3);
        assertThat(TABLE.of("3.4").unusual()).containsExactly("event-surprise");
        assertThat(TABLE.of("3.3").unusual()).containsExactly("event-simulacrum");
        // 이벤트 (2,480 + 2,440 + 2,080) ÷ 3 ≈ 2,330, 스토리 (170 + 270 + 240) ÷ 3 ≈ 230, 업적 (135 + 115 + 185) ÷ 3 = 145 → 150 (반올림),
        // 선물 (550 + 470 + 440) ÷ 3 ≈ 490
        assertThat(TABLE.averages()).containsEntry("event", 2330).containsEntry("story", 230).containsEntry("explore", 150).containsEntry("gift", 490);
    }

    @Test
    void putsTheRulesTheNoticeAndTheSurveyTogether() {
        IncomeReport report = report();

        assertThat(report.game()).isEqualTo("zzz");
        assertThat(report.currency()).isEqualTo("폴리크롬");
        assertThat(report.ticket()).isEqualTo("기밀 마스터 테이프");
        assertThat(report.pullCost()).isEqualTo(160);
        assertThat(report.reset()).isEqualTo(new IncomeReport.Reset(8, 4, 1));
        assertThat(report.versions()).extracting(IncomeReport.Version::version).containsExactly("3.5", "3.4", "3.3");

        IncomeReport.Version current = report.versions().get(1);
        assertThat(current.endsAt()).isEqualTo(END_34);
        assertThat(current.estimatedEnd()).isFalse();
        assertThat(current.detailed()).isTrue();
        assertThat(item(current, "routine-daily").jade()).isEqualTo(60);
        assertThat(item(current, "routine-weekly").kind()).isEqualTo("weekly");
        assertThat(item(current, "routine-bounty").jade()).isEqualTo(160);
        // 버전의 첫 강습전은 업데이트와 함께(공지), 그 뒤는 위키의 기수 날짜: 강습전 12/2·12/18·1/1, 격변 구간 12/11·12/25·1/8
        assertThat(labels(current, "endgame")).containsExactly("위험한 강습전 (12월 2일)", "시유 방어전 격변 구간 (12월 11일)", "위험한 강습전 (12월 18일)",
                "시유 방어전 격변 구간 (12월 25일)", "위험한 강습전 (1월 1일)", "시유 방어전 격변 구간 (1월 8일)");
        IncomeReport.Item shiyu = current.items().stream().filter(candidate -> candidate.label().equals("시유 방어전 격변 구간 (12월 11일)")).findFirst().orElseThrow();
        assertThat(shiyu.startsAt()).isEqualTo(Instant.parse("2026-12-10T20:00:00Z"));
        // 다음 기수가 열리면 끝난다
        assertThat(shiyu.endsAt()).isEqualTo(Instant.parse("2026-12-24T20:00:00Z"));
        assertThat(shiyu.kind()).isEqualTo("once");
        assertThat(shiyu.levels()).extracting(IncomeReport.Level::jade).containsExactly(780, 520, 260, 0);
        IncomeReport.Item assault = current.items().stream().filter(candidate -> candidate.label().startsWith("위험한 강습전")).findFirst().orElseThrow();
        assertThat(assault.levels()).extracting(IncomeReport.Level::jade).containsExactly(300, 200, 150, 0);
        assertThat(item(current, "event-theater").jade()).isEqualTo(920);
        assertThat(item(current, "gift-compensation-1").jade()).isEqualTo(300);
        assertThat(item(current, "gift-compensation-2").jade()).isEqualTo(300);
        assertThat(item(current, "gift-program").tickets()).isEqualTo(10);
        assertThat(item(current, "paid-monthly").jade()).isEqualTo(100);
        assertThat(item(current, "paid-pass").jade()).isEqualTo(1480);
        assertThat(item(current, "paid-pass").tickets()).isZero();
        assertThat(item(current, "extra-signal").optional()).isTrue();
        assertThat(item(current, "extra-signal").kind()).isEqualTo("monthly");
        assertThat(current.items()).extracting(IncomeReport.Item::id).doesNotHaveDuplicates();

        // 3.3에도 기수가 셋씩: 강습전 10/21·11/6·11/20, 격변 구간 10/30·11/13·11/27
        assertThat(labels(report.versions().get(2), "endgame")).containsExactly("위험한 강습전 (10월 21일)", "시유 방어전 격변 구간 (10월 30일)",
                "위험한 강습전 (11월 6일)", "시유 방어전 격변 구간 (11월 13일)", "위험한 강습전 (11월 20일)", "시유 방어전 격변 구간 (11월 27일)");
    }

    @Test
    void theNextVersionIsAnEstimateFromTheAverages() {
        IncomeReport.Version next = report().versions().get(0);

        assertThat(next.upcoming()).isTrue();
        assertThat(next.estimatedEnd()).isTrue();
        assertThat(next.detailed()).isFalse();
        assertThat(next.startsAt()).isEqualTo(END_34);
        assertThat(item(next, "event-usual").jade()).isEqualTo(2330);
        assertThat(item(next, "event-usual").basis()).isEqualTo("estimate");
        assertThat(item(next, "gift-compensation").jade()).isEqualTo(600);
        assertThat(item(next, "gift-program").tickets()).isEqualTo(10);
        assertThat(labels(next, "endgame")).hasSize(6);
    }

    @Test
    void nothingKnownIsAnEmptyReport() {
        IncomeReport report = ZzzIncome.report(new KnownVersions(List.of(), null, false), TABLE, NOW);

        assertThat(report.versions()).isEmpty();
        assertThat(report.game()).isEqualTo("zzz");
    }
}
