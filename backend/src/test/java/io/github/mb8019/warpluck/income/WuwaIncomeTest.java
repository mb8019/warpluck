package io.github.mb8019.warpluck.income;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

class WuwaIncomeTest {

    private static final IncomeTable TABLE = IncomeTable.load("wuwa");
    private static final Instant START_38 = Instant.parse("2026-11-11T20:00:00Z");
    private static final Instant END_38 = Instant.parse("2026-12-21T20:00:00Z");
    private static final Instant START_37 = Instant.parse("2026-09-29T20:00:00Z");
    private static final Instant NOW = Instant.parse("2026-12-14T00:00:00Z");
    private static final List<GameVersion.Reward> REWARDS = List.of(new GameVersion.Reward("점검 보상", 300), new GameVersion.Reward("문제 수정 보상", 300));

    private static WuwaNoticeService.Known known(Instant checkedAt, GameVersion... versions) {
        return new WuwaNoticeService.Known(List.of(versions), checkedAt, false);
    }

    private static GameVersion v38(Instant end, boolean estimated) {
        return new GameVersion(308, "3.8", "아득한 꿈속, 잔잔히 스러진 백합", START_38, end, estimated, REWARDS);
    }

    private static IncomeReport.Item item(IncomeReport.Version version, String id) {
        return version.items().stream().filter(candidate -> candidate.id().equals(id)).findFirst().orElseThrow();
    }

    @Test
    void theDataFileLoadsAndHasTheSurveyedVersions() {
        assertThat(TABLE.size()).isEqualTo(3);
        assertThat(TABLE.of("3.8").items()).extracting(IncomeReport.Item::id).contains("event-lollo", "story-main", "gift-codes");
        // 공식 공지에 글로 적힌 출석 선물 (금빛 파도의 무늬 5 + 5)
        IncomeReport.Item drizzle = TABLE.of("3.7").items().stream().filter(item -> item.id().equals("gift-drizzle")).findFirst().orElseThrow();
        assertThat(drizzle.tickets()).isEqualTo(10);
        assertThat(drizzle.basis()).isEqualTo("fixed");
    }

    @Test
    void putsTheRulesTheNoticeAndTheSurveyTogether() {
        IncomeReport report = WuwaIncome.report(known(NOW, v38(END_38, false),
                new GameVersion(307, "3.7", "거울에 잠긴 허상, 마음이 비추는 인간 세상", START_37, START_38, false, REWARDS)), TABLE, NOW);

        assertThat(report.game()).isEqualTo("wuwa");
        assertThat(report.currency()).isEqualTo("별의 소리");
        assertThat(report.ticket()).isEqualTo("금빛 파도의 무늬");
        assertThat(report.pullCost()).isEqualTo(160);
        assertThat(report.reset()).isEqualTo(new IncomeReport.Reset(8, 4, 1));
        assertThat(report.versions()).extracting(IncomeReport.Version::version).containsExactly("4.0", "3.8", "3.7");

        IncomeReport.Version current = report.versions().get(1);
        assertThat(current.startsAt()).isEqualTo(START_38);
        assertThat(current.endsAt()).isEqualTo(END_38);
        assertThat(current.upcoming()).isFalse();
        assertThat(current.estimatedEnd()).isFalse();
        assertThat(current.detailed()).isTrue();
        assertThat(item(current, "routine-daily").jade()).isEqualTo(60);
        assertThat(item(current, "routine-daily").kind()).isEqualTo("daily");
        assertThat(item(current, "routine-weekly").jade()).isEqualTo(160);
        assertThat(item(current, "endgame-tower").kind()).isEqualTo("weekly");
        assertThat(item(current, "endgame-tower").levels()).extracting(IncomeReport.Level::jade).containsExactly(200, 150, 100, 0);
        assertThat(item(current, "endgame-wastes").levels()).hasSize(4);
        assertThat(item(current, "endgame-matrix").jade()).isEqualTo(100);
        assertThat(item(current, "gift-compensation-1").jade()).isEqualTo(300);
        assertThat(item(current, "gift-compensation-2").label()).isEqualTo("문제 수정 보상");
        assertThat(item(current, "gift-login").tickets()).isEqualTo(5);
        assertThat(item(current, "paid-monthly").jade()).isEqualTo(100);
        assertThat(item(current, "paid-monthly").paid()).isEqualTo("monthly");
        assertThat(item(current, "paid-pass").jade()).isEqualTo(680);
        assertThat(item(current, "paid-pass").tickets()).isEqualTo(5);
        assertThat(item(current, "event-lollo").basis()).isEqualTo("estimate");
        // 줄의 이름표는 한 버전 안에서 겹치지 않는다 (화면이 이름표로 줄을 가린다)
        for (IncomeReport.Version version : report.versions()) {
            assertThat(version.items()).extracting(IncomeReport.Item::id).doesNotHaveDuplicates();
        }
    }

    @Test
    void theNextVersionIsAnEstimate() {
        IncomeReport report = WuwaIncome.report(known(NOW, v38(END_38, false)), TABLE, NOW);

        IncomeReport.Version next = report.versions().get(0);
        assertThat(next.version()).isEqualTo("4.0");
        assertThat(next.upcoming()).isTrue();
        assertThat(next.estimatedEnd()).isTrue();
        assertThat(next.detailed()).isFalse();
        assertThat(next.startsAt()).isEqualTo(END_38);
        assertThat(next.endsAt()).isEqualTo(END_38.plus(Duration.ofDays(42)));
        assertThat(item(next, "gift-compensation").jade()).isEqualTo(600);
        assertThat(item(next, "gift-compensation").basis()).isEqualTo("estimate");
        // 조사한 세 버전의 평균 (10 단위): 이벤트 (1,600 + 2,650 + 1,600) ÷ 3 = 1,950, 스토리 (200 + 470 + 310) ÷ 3 ≈ 330
        assertThat(item(next, "event-usual").jade()).isEqualTo(1950);
        assertThat(item(next, "story-usual").jade()).isEqualTo(330);
    }

    @Test
    void numbersTheNextVersionTheWayTheGameDoes() {
        GameVersion v32 = new GameVersion(302, "3.2", "", START_37, START_38, false, REWARDS);
        assertThat(WuwaIncome.report(known(START_37, v32), TABLE, START_37.plus(Duration.ofDays(1))).versions().get(0).version()).isEqualTo("3.3");
        assertThat(WuwaIncome.report(known(START_38, v38(END_38, false)), TABLE, NOW).versions().get(0).version()).isEqualTo("4.0");
    }

    @Test
    void aVersionWithNoKnownEndIsEstimatedAndStaysCurrentPastSixWeeks() {
        // 끝이 공지에 없으면 6주로 어림하고, 그때가 지나도 새 공지가 없으면 한 주씩 미룬다
        IncomeReport fresh = WuwaIncome.report(known(START_38.plus(Duration.ofDays(3)), v38(null, false)), TABLE, START_38.plus(Duration.ofDays(3)));
        assertThat(fresh.versions().get(1).endsAt()).isEqualTo(START_38.plus(Duration.ofDays(42)));
        assertThat(fresh.versions().get(1).estimatedEnd()).isTrue();

        // 마지막으로 받은 때가 아니라 지금으로 따진다 (공지를 한동안 못 받아도 지난 버전을 "지금"이라고 하지 않게)
        Instant late = START_38.plus(Duration.ofDays(45));
        IncomeReport overdue = WuwaIncome.report(known(START_38.plus(Duration.ofDays(3)), v38(null, false)), TABLE, late);
        assertThat(overdue.versions().get(1).endsAt()).isEqualTo(START_38.plus(Duration.ofDays(49)));
        assertThat(overdue.versions().get(0).startsAt()).isEqualTo(START_38.plus(Duration.ofDays(49)));
    }

    @Test
    void aStatedEndWaitsHalfADayForTheNextNoticeThenMovesToo() {
        // 공지에 적힌 끝: 점검이 끝나고 새 공지가 올라올 때까지 반나절은 그대로 둔다
        IncomeReport soon = WuwaIncome.report(known(END_38, v38(END_38, false)), TABLE, END_38.plus(Duration.ofHours(2)));
        assertThat(soon.versions().get(1).endsAt()).isEqualTo(END_38);
        assertThat(soon.versions().get(1).estimatedEnd()).isFalse();

        // 그래도 새 공지가 없으면(버전이 늘어났거나 공지 모양이 바뀌었으면) 어림으로 바꾸고 한 주씩 미룬다
        IncomeReport late = WuwaIncome.report(known(END_38, v38(END_38, false)), TABLE, END_38.plus(Duration.ofHours(13)));
        assertThat(late.versions().get(1).endsAt()).isEqualTo(END_38.plus(Duration.ofDays(7)));
        assertThat(late.versions().get(1).estimatedEnd()).isTrue();
        assertThat(late.versions().get(0).startsAt()).isEqualTo(END_38.plus(Duration.ofDays(7)));
    }

    @Test
    void anUnsurveyedVersionUsesAverages() {
        GameVersion v35 = new GameVersion(305, "3.5", "", Instant.parse("2026-07-09T20:00:00Z"), Instant.parse("2026-08-19T20:00:00Z"), false, List.of());
        IncomeReport report = WuwaIncome.report(known(START_38, v38(END_38, false), v35), TABLE, NOW);

        IncomeReport.Version old = report.versions().get(2);
        assertThat(old.detailed()).isFalse();
        assertThat(old.asOf()).isNull();
        assertThat(item(old, "event-usual").basis()).isEqualTo("estimate");
        assertThat(item(old, "gift-compensation").jade()).isEqualTo(600);
    }

    @Test
    void nothingKnownYetGivesNoVersions() {
        IncomeReport report = WuwaIncome.report(new WuwaNoticeService.Known(List.of(), null, false), TABLE, NOW);
        assertThat(report.versions()).isEmpty();
        assertThat(report.checkedAt()).isNull();
    }
}
