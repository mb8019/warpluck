package io.github.mb8019.warpluck.income;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

class GenshinIncomeTest {

    private static final IncomeTable TABLE = IncomeTable.load("genshin");
    /** 7.2: 2026/11/04 06:00 ~ 2026/12/16 06:00 (UTC+8) */
    private static final Instant START_72 = Instant.parse("2026-11-03T22:00:00Z");
    private static final Instant END_72 = Instant.parse("2026-12-15T22:00:00Z");
    private static final Instant START_71 = Instant.parse("2026-09-22T22:00:00Z");
    private static final Instant NOW = Instant.parse("2026-12-15T02:00:00Z");
    private static final List<GameVersion.Reward> REWARDS = List.of(new GameVersion.Reward("서버 점검 업데이트 보상", 300),
            new GameVersion.Reward("문제 수정 보상", 300));

    private static KnownVersions known(GameVersion... versions) {
        return new KnownVersions(List.of(versions), NOW, false);
    }

    private static GameVersion v72(Instant end) {
        return new GameVersion(702, "7.2", "종말의 서막", START_72, end, false, REWARDS);
    }

    private static IncomeReport.Item item(IncomeReport.Version version, String id) {
        return version.items().stream().filter(candidate -> candidate.id().equals(id)).findFirst().orElseThrow();
    }

    private static List<String> labels(IncomeReport.Version version, String group) {
        return version.items().stream().filter(candidate -> candidate.group().equals(group)).map(IncomeReport.Item::label).toList();
    }

    @Test
    void theDataFileLoadsAndLeavesTheAnniversaryOutOfTheAverages() {
        assertThat(TABLE.size()).isEqualTo(4);
        assertThat(TABLE.of("7.2").items()).extracting(IncomeReport.Item::id).contains("event-defense", "story-bonus", "gift-codes");
        assertThat(TABLE.of("7.1").unusual()).containsExactly("gift-anniversary");
        // 이벤트 (1,760 + 1,820 + 1,880 + 1,760) ÷ 4 = 1,805 → 1,810, 스토리 (740 + 1,130 + 750 + 1,500) ÷ 4 = 1,030,
        // 탐사·업적 (15 + 770 + 60 + 1,045) ÷ 4 = 472.5 → 470, 선물은 주년 선물 1,600을 빼고 (80 + 1,140) ÷ 4 = 305 → 310
        assertThat(TABLE.averages()).containsEntry("event", 1810).containsEntry("story", 1030).containsEntry("explore", 470).containsEntry("gift", 310);
    }

    @Test
    void putsTheRulesTheNoticeAndTheSurveyTogether() {
        IncomeReport report = GenshinIncome.report(known(v72(END_72), new GameVersion(701, "7.1", "죽음의 진혼곡", START_71, START_72, false, REWARDS)),
                TABLE, NOW);

        assertThat(report.game()).isEqualTo("genshin");
        assertThat(report.currency()).isEqualTo("원석");
        assertThat(report.ticket()).isEqualTo("뒤얽힌 인연");
        assertThat(report.pullCost()).isEqualTo(160);
        assertThat(report.reset()).isEqualTo(new IncomeReport.Reset(8, 4, 1));
        assertThat(report.versions()).extracting(IncomeReport.Version::version).containsExactly("7.3", "7.2", "7.1");

        IncomeReport.Version current = report.versions().get(1);
        assertThat(current.name()).isEqualTo("종말의 서막");
        assertThat(current.endsAt()).isEqualTo(END_72);
        assertThat(current.estimatedEnd()).isFalse();
        assertThat(current.detailed()).isTrue();
        assertThat(item(current, "routine-daily").jade()).isEqualTo(60);
        // 7.2에 새로 열리는 것: 나선 비경 11월 16일, 현실 속 환상극 12월 1일, 그리고 버전이 끝나기 두 시간 전(12월 16일 04:00)에 열리는 나선 비경
        // (공지도 "7.2 버전 업데이트 완료 후, 두 번째 나선 비경이 12월 16일에"라고 7.2 것으로 적는다)
        assertThat(labels(current, "endgame")).containsExactly("나선 비경 (11월 16일)", "현실 속 환상극 (12월 1일)", "나선 비경 (12월 16일)", "지맥 제압전")
                .doesNotContain("현실 속 환상극 (11월 1일)");
        IncomeReport.Item abyss = current.items().stream().filter(candidate -> candidate.label().equals("나선 비경 (11월 16일)")).findFirst().orElseThrow();
        assertThat(abyss.startsAt()).isEqualTo(Instant.parse("2026-11-15T20:00:00Z"));
        assertThat(abyss.kind()).isEqualTo("once");
        // 다음 달 16일에 새로 열리면 이 기수는 끝난다 ("오늘부터 남은 것"에서 빠진다)
        assertThat(abyss.endsAt()).isEqualTo(Instant.parse("2026-12-15T20:00:00Z"));
        assertThat(abyss.levels()).extracting(IncomeReport.Level::jade).containsExactly(800, 600, 400, 0);
        IncomeReport.Item theater = current.items().stream().filter(candidate -> candidate.label().startsWith("현실 속 환상극")).findFirst().orElseThrow();
        assertThat(theater.startsAt()).isEqualTo(Instant.parse("2026-11-30T20:00:00Z"));
        assertThat(theater.levels()).extracting(IncomeReport.Level::jade).containsExactly(1000, 800, 440, 0);
        // 단계 이름은 두 콘텐츠가 같다 (화면이 단추 하나로 고른다)
        assertThat(theater.levels()).extracting(IncomeReport.Level::label).isEqualTo(abyss.levels().stream().map(IncomeReport.Level::label).toList());
        assertThat(item(current, "endgame-stygian").jade()).isEqualTo(450);
        assertThat(item(current, "endgame-stygian").startsAt()).isEqualTo(Instant.parse("2026-11-11T02:00:00Z"));
        assertThat(item(current, "gift-compensation-1").jade()).isEqualTo(300);
        assertThat(item(current, "gift-compensation-2").label()).isEqualTo("문제 수정 보상");
        assertThat(item(current, "paid-monthly").jade()).isEqualTo(100);
        assertThat(item(current, "paid-monthly").paid()).isEqualTo("monthly");
        assertThat(item(current, "paid-pass").jade()).isEqualTo(680);
        assertThat(item(current, "paid-pass").tickets()).isEqualTo(4);
        assertThat(item(current, "extra-stardust").optional()).isTrue();
        assertThat(item(current, "extra-stardust").tickets()).isEqualTo(5);
        assertThat(item(current, "extra-hoyolab").kind()).isEqualTo("monthly");
        assertThat(item(current, "event-defense").jade()).isEqualTo(920);
        // 6주년 선물은 7.1에만
        assertThat(item(report.versions().get(2), "gift-anniversary").tickets()).isEqualTo(10);
        for (IncomeReport.Version version : report.versions()) {
            assertThat(version.items()).extracting(IncomeReport.Item::id).doesNotHaveDuplicates();
        }
    }

    @Test
    void theNextVersionIsAnEstimate() {
        IncomeReport report = GenshinIncome.report(known(v72(END_72)), TABLE, NOW);

        IncomeReport.Version next = report.versions().get(0);
        assertThat(next.version()).isEqualTo("7.3");
        assertThat(next.upcoming()).isTrue();
        assertThat(next.estimatedEnd()).isTrue();
        assertThat(next.detailed()).isFalse();
        assertThat(next.startsAt()).isEqualTo(END_72);
        assertThat(next.endsAt()).isEqualTo(END_72.plus(Duration.ofDays(42)));
        // 12/16 06:00 ~ 1/27 06:00 (UTC+8): 환상극 1월 1일, 나선 비경 1월 16일 (12월 16일 04:00은 앞 버전 것)
        assertThat(labels(next, "endgame")).containsExactly("현실 속 환상극 (1월 1일)", "나선 비경 (1월 16일)", "지맥 제압전");
        assertThat(item(next, "gift-compensation").jade()).isEqualTo(600);
        assertThat(item(next, "event-usual").jade()).isEqualTo(1810);
        assertThat(item(next, "gift-usual").jade()).isEqualTo(310);
        assertThat(item(next, "event-usual").basis()).isEqualTo("estimate");
    }

    @Test
    void aVersionWithNoKnownEndIsEstimatedAndStaysCurrentPastSixWeeks() {
        IncomeReport fresh = GenshinIncome.report(known(v72(null)), TABLE, START_72.plus(Duration.ofDays(3)));
        assertThat(fresh.versions().get(1).endsAt()).isEqualTo(START_72.plus(Duration.ofDays(42)));
        assertThat(fresh.versions().get(1).estimatedEnd()).isTrue();

        IncomeReport overdue = GenshinIncome.report(known(v72(null)), TABLE, START_72.plus(Duration.ofDays(45)));
        assertThat(overdue.versions().get(1).endsAt()).isEqualTo(START_72.plus(Duration.ofDays(49)));
        assertThat(overdue.versions().get(0).startsAt()).isEqualTo(START_72.plus(Duration.ofDays(49)));

        // 점검 예고에 적힌 끝은 반나절은 그대로 두고, 그 뒤에도 새 안내가 없으면 미룬다
        assertThat(GenshinIncome.report(known(v72(END_72)), TABLE, END_72.plus(Duration.ofHours(3))).versions().get(1).endsAt()).isEqualTo(END_72);
        assertThat(GenshinIncome.report(known(v72(END_72)), TABLE, END_72.plus(Duration.ofHours(13))).versions().get(1).endsAt())
                .isEqualTo(END_72.plus(Duration.ofDays(7)));
    }

    @Test
    void numbersTheNextVersionAndUsesAveragesForAnUnsurveyedOne() {
        GameVersion v68 = new GameVersion(608, "6.8", "", START_71, START_72, false, List.of());
        IncomeReport report = GenshinIncome.report(new KnownVersions(List.of(v68), START_71, false), TABLE, START_71.plus(Duration.ofDays(1)));
        assertThat(report.versions().get(0).version()).isEqualTo("7.0");
        IncomeReport.Version old = report.versions().get(1);
        assertThat(old.detailed()).isFalse();
        assertThat(old.asOf()).isNull();
        assertThat(item(old, "story-usual").jade()).isEqualTo(1030);
        assertThat(item(old, "gift-compensation").basis()).isEqualTo("estimate");
    }

    @Test
    void nothingKnownYetGivesNoVersions() {
        IncomeReport report = GenshinIncome.report(new KnownVersions(List.of(), null, false), TABLE, NOW);
        assertThat(report.versions()).isEmpty();
        assertThat(report.checkedAt()).isNull();
    }
}
