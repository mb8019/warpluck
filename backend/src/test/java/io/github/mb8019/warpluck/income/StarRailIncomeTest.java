package io.github.mb8019.warpluck.income;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;

import org.junit.jupiter.api.Test;

import io.github.mb8019.warpluck.endgame.EndgameSchedule;
import io.github.mb8019.warpluck.endgame.EndgameService;
import io.github.mb8019.warpluck.endgame.StarRailVersion;

import tools.jackson.databind.json.JsonMapper;

class StarRailIncomeTest {

    private static final IncomeTable TABLE = IncomeTable.load("starrail");
    private static final Instant CHECKED = Instant.parse("2026-12-14T10:00:00Z");
    private static final List<StarRailVersion.Reward> REWARDS = List.of(new StarRailVersion.Reward("서버 점검 보상", 300),
            new StarRailVersion.Reward("문제수정 보상", 300));
    private static final StarRailVersion V47 = new StarRailVersion(407, "4.7", "지금, 뭇별을 웃음으로", Instant.parse("2026-11-10T22:00:00Z"),
            Instant.parse("2026-12-22T22:00:00Z"), REWARDS, 20);
    private static final StarRailVersion V46 = new StarRailVersion(406, "4.6", "달 뜨기 전, 괴수와 춤을", Instant.parse("2026-09-27T22:00:00Z"),
            Instant.parse("2026-11-10T22:00:00Z"), REWARDS, 10);
    private static final StarRailVersion V45 = new StarRailVersion(405, "4.5", "천성에 던진 승부수", Instant.parse("2026-08-25T22:00:00Z"),
            Instant.parse("2026-09-27T22:00:00Z"), REWARDS, 10);
    /** 공지 4.5~4.7에 적힌 기수 (이상 중재는 성옥을 주지 않는다) */
    private static final List<EndgameSchedule.Season> SEASONS = List.of(
            season("as", "종말의 환영", "선객과 천랑", "2026-08-30T20:00:00Z", "2026-10-04T20:00:00Z"),
            season("pf", "허구 이야기", "입계의 서막", "2026-09-13T20:00:00Z", "2026-10-18T20:00:00Z"),
            season("moc", "혼돈의 기억", "내세로의 도하", "2026-09-27T23:00:06Z", "2026-11-01T20:00:00Z"),
            season("aa", "이상 중재", "낙엽귀근", "2026-09-27T23:00:06Z", "2026-11-10T23:00:03Z"),
            season("as", "종말의 환영", "지배와 망각", "2026-10-04T20:00:00Z", "2026-11-15T20:00:00Z"),
            season("pf", "허구 이야기", "취상 작문", "2026-10-18T20:00:00Z", "2026-11-29T20:00:00Z"),
            season("moc", "혼돈의 기억", "적자생존", "2026-11-01T20:00:00Z", "2026-12-13T20:00:00Z"),
            season("aa", "이상 중재", "히든 스테이지", "2026-11-10T23:00:03Z", null),
            season("as", "종말의 환영", "항법과 어둠", "2026-11-15T20:00:00Z", "2026-12-27T20:00:00Z"),
            season("pf", "허구 이야기", "허구의 이치화", "2026-11-29T20:00:00Z", "2027-01-10T20:00:00Z"),
            season("moc", "혼돈의 기억", "칠흑의 잔음", "2026-12-13T20:00:00Z", "2027-01-24T20:00:00Z"));

    private static EndgameSchedule.Season season(String mode, String title, String name, String start, String end) {
        return new EndgameSchedule.Season(mode, title, name, Instant.parse(start), end == null ? null : Instant.parse(end));
    }

    private static IncomeReport report(String nextLabel) {
        return StarRailIncome.report(new EndgameService.Versions(List.of(V47, V46, V45), SEASONS, null, nextLabel, CHECKED, false), TABLE);
    }

    private static int jade(IncomeReport.Version version, String group) {
        return version.items().stream().filter(item -> item.group().equals(group)).mapToInt(IncomeReport.Item::jade).sum();
    }

    @Test
    void listsTheVersionsNewestFirstWithTheNextOneEstimated() {
        IncomeReport report = report("4.8");
        assertThat(report.game()).isEqualTo("starrail");
        assertThat(report.currency()).isEqualTo("성옥");
        assertThat(report.pullCost()).isEqualTo(160);
        assertThat(report.reset()).isEqualTo(new IncomeReport.Reset(8, 4, 1));
        assertThat(report.checkedAt()).isEqualTo(CHECKED);
        assertThat(report.versions()).extracting(IncomeReport.Version::version, IncomeReport.Version::upcoming, IncomeReport.Version::detailed)
                .containsExactly(tuple("4.8", true, false), tuple("4.7", false, true), tuple("4.6", false, true), tuple("4.5", false, true));
        // 다음 버전: 지금 버전이 끝나는 때부터 6주
        IncomeReport.Version next = report.versions().get(0);
        assertThat(next.startsAt()).isEqualTo(Instant.parse("2026-12-22T22:00:00Z"));
        assertThat(next.endsAt()).isEqualTo(Instant.parse("2027-02-02T22:00:00Z"));
        assertThat(next.estimatedEnd()).isTrue();
        assertThat(next.asOf()).isNull();
        // 이름을 아직 모르면 빈 글
        // 다음 버전 이름이 공지에 아직 안 보이면 번호를 하나 올려 적는다
        assertThat(report(null).versions().get(0).version()).isEqualTo("4.8");
    }

    @Test
    void theCurrentVersionAddsUpRulesNoticeAndSurveyedNumbers() {
        IncomeReport.Version version = report("4.8").versions().get(1);
        assertThat(version.name()).isEqualTo("지금, 뭇별을 웃음으로");
        assertThat(version.estimatedEnd()).isFalse();
        assertThat(version.asOf()).isEqualTo("2026-12-14");
        assertThat(version.items()).extracting(IncomeReport.Item::id, IncomeReport.Item::kind, IncomeReport.Item::jade, IncomeReport.Item::tickets,
                IncomeReport.Item::basis).containsExactly(
                        tuple("routine-daily", "daily", 60, 0, "fixed"),
                        tuple("routine-weekly", "weekly", 225, 0, "fixed"),
                        // 이 버전 동안 열리는 기수 셋 (11/16 종말, 11/30 허구, 12/14 혼돈: 서버 시간)
                        tuple("endgame-as-1794772800", "once", 800, 0, "fixed"),
                        tuple("endgame-pf-1795982400", "once", 800, 0, "fixed"),
                        tuple("endgame-moc-1797192000", "once", 800, 0, "fixed"),
                        tuple("event-fluffy-movie", "once", 1200, 0, "wiki"),
                        tuple("event-road-to-fame", "once", 500, 0, "wiki"),
                        tuple("story-trailblaze", "once", 490, 0, "wiki"),
                        tuple("explore-play", "once", 270, 0, "wiki"),
                        tuple("explore-treasure", "once", 220, 0, "estimate"),
                        tuple("explore-achievement", "once", 275, 0, "wiki"),
                        tuple("gift-compensation-1", "once", 300, 0, "fixed"),
                        tuple("gift-compensation-2", "once", 300, 0, "fixed"),
                        tuple("gift-login", "once", 0, 20, "fixed"),
                        tuple("gift-trial", "once", 160, 0, "wiki"),
                        tuple("gift-codes", "once", 300, 0, "wiki"),
                        tuple("paid-monthly", "daily", 100, 0, "fixed"),
                        tuple("paid-pass", "once", 680, 4, "fixed"),
                        tuple("extra-embers", "monthly", 0, 5, "fixed"),
                        tuple("extra-hoyolab", "monthly", 60, 0, "wiki"));
        // 고난이도는 얼마나 깨는지 고른다: 전부 + 추가 보상 900, 별 전부 800(60×8 + 80×4), 절반 360(60×6), 안 함
        IncomeReport.Item season = version.items().get(2);
        assertThat(season.label()).isEqualTo("종말의 환영 · 항법과 어둠");
        assertThat(season.startsAt()).isEqualTo(Instant.parse("2026-11-15T20:00:00Z"));
        assertThat(season.endsAt()).isEqualTo(Instant.parse("2026-12-27T20:00:00Z"));
        assertThat(season.levels()).extracting(IncomeReport.Level::jade).containsExactly(900, 800, 360, 0);
        // 돈을 쓰는 것과 고르면 더하는 것
        assertThat(version.items()).filteredOn(item -> item.paid() != null).extracting(IncomeReport.Item::id, IncomeReport.Item::paid)
                .containsExactly(tuple("paid-monthly", "monthly"), tuple("paid-pass", "pass"));
        assertThat(version.items()).filteredOn(IncomeReport.Item::optional).extracting(IncomeReport.Item::id)
                .containsExactly("extra-embers", "extra-hoyolab");
        // 끝나는 때가 있는 줄 (지난 것은 화면이 "오늘부터"에서 뺀다)
        assertThat(version.items()).filteredOn(item -> item.id().equals("gift-codes")).extracting(IncomeReport.Item::endsAt)
                .containsExactly(Instant.parse("2026-12-12T16:00:00Z"));
        assertThat(new HashSet<>(version.items().stream().map(IncomeReport.Item::id).toList())).hasSameSizeAs(version.items());
    }

    @Test
    void olderVersionsCountTheSeasonsThatOpenedInThem() {
        IncomeReport report = report("4.8");
        // 4.6에는 넷 (업데이트와 함께 열린 혼돈의 기억 하나 더), 4.5(33일)에는 둘
        assertThat(report.versions().get(2).items()).filteredOn(item -> item.group().equals("endgame")).extracting(IncomeReport.Item::label)
                .containsExactly("혼돈의 기억 · 내세로의 도하", "종말의 환영 · 지배와 망각", "허구 이야기 · 취상 작문", "혼돈의 기억 · 적자생존");
        assertThat(report.versions().get(3).items()).filteredOn(item -> item.group().equals("endgame")).extracting(IncomeReport.Item::label)
                .containsExactly("종말의 환영 · 선객과 천랑", "허구 이야기 · 입계의 서막");
        assertThat(jade(report.versions().get(2), "event")).isEqualTo(2700);
        assertThat(jade(report.versions().get(3), "story")).isEqualTo(660);
    }

    @Test
    void theNextVersionIsAllEstimates() {
        IncomeReport.Version next = report("4.8").versions().get(0);
        // 고난이도: 같은 콘텐츠의 앞 기수가 끝나는 때(12/28 종말, 1/11 허구, 1/25 혼돈)에 열린다고 본다
        assertThat(next.items()).filteredOn(item -> item.group().equals("endgame"))
                .extracting(IncomeReport.Item::label, IncomeReport.Item::startsAt, IncomeReport.Item::basis).containsExactly(
                        tuple("종말의 환영 (다음 기수)", Instant.parse("2026-12-27T20:00:00Z"), "estimate"),
                        tuple("허구 이야기 (다음 기수)", Instant.parse("2027-01-10T20:00:00Z"), "estimate"),
                        tuple("혼돈의 기억 (다음 기수)", Instant.parse("2027-01-24T20:00:00Z"), "estimate"));
        // 조사한 세 버전의 평균 (10 단위): 이벤트 (1700+2700+1500)/3, 스토리 (490+500+660)/3, 탐사 (765+415+930)/3, 선물 (460+380+380)/3
        assertThat(next.items()).filteredOn(item -> item.id().endsWith("-usual"))
                .extracting(IncomeReport.Item::id, IncomeReport.Item::jade, IncomeReport.Item::basis, IncomeReport.Item::note).containsExactly(
                        tuple("event-usual", 1970, "estimate", "지난 3개 버전의 평균이에요"),
                        tuple("story-usual", 550, "estimate", "지난 3개 버전의 평균이에요"),
                        tuple("explore-usual", 700, "estimate", "지난 3개 버전의 평균이에요"),
                        tuple("gift-usual", 410, "estimate", "지난 3개 버전의 평균이에요"));
        // 공지가 아직 없으니 점검 보상·출석 티켓도 늘 주던 만큼으로
        assertThat(next.items()).filteredOn(item -> item.id().equals("gift-compensation") || item.id().equals("gift-login"))
                .extracting(IncomeReport.Item::jade, IncomeReport.Item::tickets, IncomeReport.Item::basis)
                .containsExactly(tuple(600, 0, "estimate"), tuple(0, 10, "estimate"));
        assertThat(next.items()).filteredOn(item -> item.basis().equals("fixed")).extracting(IncomeReport.Item::id)
                .containsExactly("routine-daily", "routine-weekly", "paid-monthly", "paid-pass", "extra-embers");
    }

    @Test
    void aVersionWithoutSurveyedNumbersUsesTheAverages() {
        // 막 열린 4.8: 공지는 있고(기간·보상) 조사한 숫자는 아직 없다. 끝나는 때를 모르는 가장 새 버전은 6주로 어림한다
        StarRailVersion fresh = new StarRailVersion(408, "4.8", "새 버전", Instant.parse("2026-12-22T22:00:00Z"), null, REWARDS, 10);
        IncomeReport report = StarRailIncome.report(new EndgameService.Versions(List.of(fresh, V47, V46), SEASONS, null, null, CHECKED, true), TABLE);
        assertThat(report.stale()).isTrue();
        assertThat(report.versions()).extracting(IncomeReport.Version::version, IncomeReport.Version::upcoming, IncomeReport.Version::detailed,
                IncomeReport.Version::estimatedEnd).containsExactly(tuple("4.9", true, false, true), tuple("4.8", false, false, true),
                        tuple("4.7", false, true, false), tuple("4.6", false, true, false));
        IncomeReport.Version current = report.versions().get(1);
        assertThat(current.endsAt()).isEqualTo(Instant.parse("2027-02-02T22:00:00Z"));
        assertThat(current.items()).filteredOn(item -> item.group().equals("gift")).extracting(IncomeReport.Item::id, IncomeReport.Item::basis)
                .containsExactly(tuple("gift-compensation-1", "fixed"), tuple("gift-compensation-2", "fixed"), tuple("gift-login", "fixed"),
                        tuple("gift-usual", "estimate"));
        assertThat(jade(current, "event")).isEqualTo(1970);
        // 그다음 버전은 어림한 끝에서 이어진다
        assertThat(report.versions().get(0).startsAt()).isEqualTo(Instant.parse("2027-02-02T22:00:00Z"));
    }

    @Test
    void aVersionThatRunsPastSixWeeksStaysCurrent() {
        // 끝나는 때가 공지에 없는 버전이 6주를 넘겼다: 다음 버전 공지가 없으니 아직 그 버전이다 (한 주씩 미룬다)
        StarRailVersion late = new StarRailVersion(408, "4.8", "긴 버전", Instant.parse("2026-10-01T22:00:00Z"), null, REWARDS, 10);
        IncomeReport report = StarRailIncome.report(new EndgameService.Versions(List.of(late), SEASONS, null, null, CHECKED, false), TABLE);
        // 10-01 + 42일 = 11-12, 거기서 한 주씩: 11-19, 11-26, 12-03, 12-10, 12-17 (확인한 때 12-14를 처음 넘는 날)
        assertThat(report.versions().get(1).endsAt()).isEqualTo(Instant.parse("2026-12-17T22:00:00Z"));
        assertThat(report.versions().get(0).startsAt()).isEqualTo(Instant.parse("2026-12-17T22:00:00Z"));
    }

    @Test
    void nothingToShowBeforeTheNoticesAreRead() {
        IncomeReport report = StarRailIncome.report(new EndgameService.Versions(List.of(), List.of(), null, null, null, false), TABLE);
        assertThat(report.versions()).isEmpty();
        assertThat(report.checkedAt()).isNull();
    }

    @Test
    void theSurveyedTableIsChecked() {
        assertThat(TABLE.size()).isEqualTo(3);
        assertThat(TABLE.of("4.7").items()).isNotEmpty();
        assertThat(TABLE.of("9.9")).isNull();
        // 잘못 적은 자료는 서버가 뜨지 않게 막는다
        for (String bad : List.of(
                "{\"versions\":{\"4.9\":{\"asOf\":\"2027-01-01\",\"items\":[]}}}",
                "{\"versions\":{\"4.9\":{\"items\":[{\"id\":\"event-a\",\"group\":\"event\",\"label\":\"가\",\"jade\":100,\"basis\":\"wiki\"}]}}}",
                "{\"versions\":{\"next\":{\"asOf\":\"2027-01-01\",\"items\":[{\"id\":\"event-a\",\"group\":\"event\",\"label\":\"가\",\"jade\":100,\"basis\":\"wiki\"}]}}}",
                item("\"id\":\"event-a\",\"group\":\"event\",\"label\":\"가\",\"jade\":100,\"basis\":\"guess\""),
                item("\"id\":\"story-a\",\"group\":\"event\",\"label\":\"가\",\"jade\":100,\"basis\":\"wiki\""),
                item("\"id\":\"event-a\",\"group\":\"paid\",\"label\":\"가\",\"jade\":100,\"basis\":\"wiki\""),
                item("\"id\":\"event-a\",\"group\":\"event\",\"label\":\"\",\"jade\":100,\"basis\":\"wiki\""),
                item("\"id\":\"event-a\",\"group\":\"event\",\"label\":\"가\",\"jade\":-5,\"basis\":\"wiki\""),
                item("\"id\":\"event-a\",\"group\":\"event\",\"label\":\"가\",\"jade\":0,\"basis\":\"wiki\""),
                item("\"id\":\"gift-login\",\"group\":\"gift\",\"label\":\"가\",\"jade\":100,\"basis\":\"wiki\""),
                item("\"id\":\"event-usual\",\"group\":\"event\",\"label\":\"가\",\"jade\":100,\"basis\":\"wiki\""),
                item("\"id\":\"event-a\",\"group\":\"event\",\"label\":\"가\",\"jade\":999999,\"basis\":\"wiki\""),
                item("\"id\":\"event-a\",\"group\":\"event\",\"label\":\"가\",\"jade\":100,\"basis\":\"wiki\",\"endsAt\":\"내일\""),
                item("\"id\":\"event-a\",\"group\":\"event\",\"label\":\"가\",\"jade\":100,\"basis\":\"wiki\"},{\"id\":\"event-a\",\"group\":\"event\",\"label\":\"나\",\"jade\":100,\"basis\":\"wiki\""))) {
            assertThatThrownBy(() -> IncomeTable.parse(JsonMapper.shared().readTree(bad))).as(bad).isInstanceOf(IllegalStateException.class);
        }
    }

    private static String item(String fields) {
        return "{\"versions\":{\"4.9\":{\"asOf\":\"2027-01-01\",\"items\":[{" + fields + "}]}}}";
    }
}
