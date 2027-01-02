package io.github.mb8019.warpluck.agenda;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.github.mb8019.warpluck.bluearchive.BlueArchiveCouponService;
import io.github.mb8019.warpluck.bluearchive.FutureSchedule;
import io.github.mb8019.warpluck.bluearchive.MollulogFutureService;
import io.github.mb8019.warpluck.broadcast.Broadcast;
import io.github.mb8019.warpluck.broadcast.BroadcastList;
import io.github.mb8019.warpluck.broadcast.BroadcastProperties;
import io.github.mb8019.warpluck.broadcast.BroadcastService;
import io.github.mb8019.warpluck.codes.RedeemCodeService;
import io.github.mb8019.warpluck.codes.RedeemCodes;
import io.github.mb8019.warpluck.endgame.EndgameSchedule;
import io.github.mb8019.warpluck.endgame.EndgameService;
import io.github.mb8019.warpluck.eternalreturn.EternalReturnCouponService;
import io.github.mb8019.warpluck.lostark.LostArkNews;
import io.github.mb8019.warpluck.lostark.LostArkNewsService;
import io.github.mb8019.warpluck.silverpalace.SilverPalaceCodeService;
import io.github.mb8019.warpluck.trickcal.TrickcalCouponService;
import io.github.mb8019.warpluck.game.Game;
import io.github.mb8019.warpluck.limbus.LimbusNews;
import io.github.mb8019.warpluck.limbus.LimbusNewsService;
import io.github.mb8019.warpluck.limbus.LimbusRewardList;
import io.github.mb8019.warpluck.limbus.LimbusRewardService;
import io.github.mb8019.warpluck.silverpalace.SilverPalaceRewardList;
import io.github.mb8019.warpluck.silverpalace.SilverPalaceRewardService;

class AgendaServiceTest {

    /** 한국 시간 2026년 11월 27일 오후 2시 */
    private static final Instant NOW = Instant.parse("2026-11-27T05:00:00Z");
    private static final Instant CHECKED = Instant.parse("2026-11-27T04:55:00Z");

    private final RedeemCodeService redeemCodes = mock(RedeemCodeService.class);
    private final BlueArchiveCouponService blueArchive = mock(BlueArchiveCouponService.class);
    private final EternalReturnCouponService eternalReturn = mock(EternalReturnCouponService.class);
    private final SilverPalaceCodeService silverPalace = mock(SilverPalaceCodeService.class);
    private final TrickcalCouponService trickcal = mock(TrickcalCouponService.class);
    private final BroadcastService broadcasts = mock(BroadcastService.class);
    private final BroadcastProperties broadcastProperties = mock(BroadcastProperties.class);
    private final MollulogFutureService futures = mock(MollulogFutureService.class);
    private final EndgameService endgame = mock(EndgameService.class);
    private final SilverPalaceRewardService silverPalaceRewards = mock(SilverPalaceRewardService.class);
    private final LostArkNewsService lostArk = mock(LostArkNewsService.class);
    private final LimbusRewardService limbusRewards = mock(LimbusRewardService.class);
    private final LimbusNewsService limbusNews = mock(LimbusNewsService.class);

    private static Instant at(String time) {
        return Instant.parse(time);
    }

    private static RedeemCodes codes(String game, RedeemCodes.Code... codes) {
        return new RedeemCodes(game, true, List.of(codes), CHECKED, false);
    }

    private static RedeemCodes.Code code(String code, String expiresAt, String... rewards) {
        return new RedeemCodes.Code(code, List.of(rewards), null, expiresAt == null ? null : at(expiresAt), null);
    }

    private static FutureSchedule.Recruitment pickup(String student, String since, String until) {
        return new FutureSchedule.Recruitment("usual", true, false, student, null, at(since), at(until));
    }

    @BeforeEach
    void setUp() {
        for (Game game : Game.values()) {
            when(redeemCodes.codesForPage(game)).thenReturn(codes(game.slug()));
        }
        when(blueArchive.codesForPage()).thenReturn(codes("bluearchive"));
        when(eternalReturn.codesForPage()).thenReturn(codes("eternalreturn"));
        when(silverPalace.codesForPage()).thenReturn(codes("silverpalace"));
        when(trickcal.codes()).thenReturn(codes("trickcal"));
        when(broadcastProperties.enabled()).thenReturn(true);
        when(broadcasts.list(any())).thenAnswer(invocation -> new BroadcastList(invocation.getArgument(0), List.of(), CHECKED, false));
        when(futures.scheduleForPage()).thenReturn(new FutureSchedule(List.of(), CHECKED, false));
        when(endgame.schedule()).thenReturn(new EndgameSchedule("starrail", List.of(), CHECKED, false));
        when(limbusRewards.rewards()).thenReturn(new LimbusRewardList(List.of(), CHECKED, false));
        when(limbusNews.news()).thenReturn(new LimbusNews(List.of(), List.of(), List.of(), null, CHECKED, false));
    }

    private Agenda agenda() {
        return new AgendaService(redeemCodes, blueArchive, eternalReturn, silverPalace, trickcal, broadcasts, broadcastProperties, futures, endgame, limbusRewards, limbusNews,
                silverPalaceRewards, lostArk, Clock.fixed(NOW, ZoneOffset.UTC)).agenda();
    }

    @Test
    void nothingScheduledIsAnEmptyList() {
        Agenda agenda = agenda();
        assertThat(agenda.items()).isEmpty();
        assertThat(agenda.generatedAt()).isEqualTo(NOW);
    }

    @Test
    void couponDeadlinesWithinAMonth() {
        when(redeemCodes.codesForPage(Game.WUTHERING_WAVES)).thenReturn(codes("wuwa",
                code("WUWA40LIVE", "2026-11-29T15:00:00Z", "별의 소리 ×100", "클램 코인 ×40,000"),
                // 날짜만 아는 목록: 12월 2일 끝(UTC 0시)으로 받아 둔 값은 "12월 2일까지"라서 그 날짜의 일정으로
                code("WUWADATEONLY", "2026-12-03T00:00:00Z", "별의 소리 ×50"),
                // 기한을 모르는 코드, 이미 끝난 코드, 한 달 넘게 남은 코드는 없다
                code("WUTHERINGGIFT", null, "별의 소리 ×50"),
                code("OLDCODE", "2026-11-27T04:00:00Z"),
                code("FARCODE", "2027-01-15T00:00:00Z")));
        when(eternalReturn.codesForPage()).thenReturn(codes("eternalreturn",
                code("KGA26ESPORTS", "2026-11-27T15:00:00Z", "200 이벤트 NP (7일)", "시즌 조각팩 3개", "A", "B", "C", "D"),
                // 같은 코드가 두 번 와도 한 줄
                code("KGA26ESPORTS", "2026-11-27T15:00:00Z")));

        assertThat(agenda().items()).extracting(Agenda.Item::game, Agenda.Item::kind, Agenda.Item::title, Agenda.Item::detail, Agenda.Item::at,
                Agenda.Item::dateOnly, Agenda.Item::page).containsExactly(
                        tuple("eternalreturn", "code-end", "KGA26ESPORTS", "200 이벤트 NP (7일) · 시즌 조각팩 3개 · A · B 외 2", at("2026-11-27T15:00:00Z"), false,
                                "codes"),
                        tuple("wuwa", "code-end", "WUWA40LIVE", "별의 소리 ×100 · 클램 코인 ×40,000", at("2026-11-29T15:00:00Z"), false, "codes"),
                        // 한국 시간 12월 2일 0시
                        tuple("wuwa", "code-end", "WUWADATEONLY", "별의 소리 ×50", at("2026-12-01T15:00:00Z"), true, "codes"));
    }

    @Test
    void couponsReadFromNoticesKeepTheirTimeEvenAtUtcMidnight() {
        // 이터널 리턴 공지의 "12월 17일 08:59(KST)까지"는 UTC 0시지만 시각까지 아는 값이다
        when(eternalReturn.codesForPage()).thenReturn(codes("eternalreturn", code("S13GLORYSTART", "2026-12-17T00:00:00Z")));

        assertThat(agenda().items()).extracting(Agenda.Item::at, Agenda.Item::dateOnly).containsExactly(tuple(at("2026-12-17T00:00:00Z"), false));
    }

    @Test
    void silverPalaceCodeDeadlinesKeepTheirTime() {
        // 12월 21일 23:59(UTC+8)까지 = 한국 시간 12월 22일 오전 12:59까지: 날짜만 아는 값으로 보지 않는다
        when(silverPalace.codesForPage()).thenReturn(codes("silverpalace",
                code("SILVERPALACE1214", "2026-12-21T16:00:00Z", "리액터 결정 1,600", "온스 30,000"),
                // UTC 0시에 끝나도 시각까지 아는 값
                code("SPMIDNIGHT", "2026-12-10T00:00:00Z")));

        assertThat(agenda().items()).extracting(Agenda.Item::game, Agenda.Item::kind, Agenda.Item::title, Agenda.Item::detail, Agenda.Item::at,
                Agenda.Item::dateOnly, Agenda.Item::page).containsExactly(
                        tuple("silverpalace", "code-end", "SPMIDNIGHT", null, at("2026-12-10T00:00:00Z"), false, "codes"),
                        tuple("silverpalace", "code-end", "SILVERPALACE1214", "리액터 결정 1,600 · 온스 30,000", at("2026-12-21T16:00:00Z"), false, "codes"));
    }

    @Test
    void trickcalCouponsKeepTheMinuteAndTheDateOnlyOnes() {
        when(trickcal.codes()).thenReturn(codes("trickcal", code("NEWYEARGIFT", "2026-12-10T02:00:00Z", "엘리프 2,027개"), code("DATEONLY", "2026-12-12T00:00:00Z")));
        assertThat(agenda().items()).extracting(Agenda.Item::game, Agenda.Item::title, Agenda.Item::at, Agenda.Item::dateOnly, Agenda.Item::page)
                .containsExactly(tuple("trickcal", "NEWYEARGIFT", at("2026-12-10T02:00:00Z"), false, "codes"),
                        // 12월 11일까지: 한국 시간 12월 11일 0시
                        tuple("trickcal", "DATEONLY", at("2026-12-10T15:00:00Z"), true, "codes"));
    }

    @Test
    void lostArkEventDeadlinesAndMaintenance() {
        Instant soon = NOW.plus(java.time.Duration.ofDays(2));
        Instant later = NOW.plus(java.time.Duration.ofDays(9));
        LostArkNews.Event ending = new LostArkNews.Event("/News/Notice/Views/1", "핫타임", "https://lostark.game.onstove.com/News/Notice/Views/1", NOW, soon,
                List.of(new LostArkNews.Extra("보상 수령 기간", later)));
        LostArkNews.Event openEnded = new LostArkNews.Event("/News/Notice/Views/2", "끝을 모름", "https://lostark.game.onstove.com/News/Notice/Views/2", NOW, null, List.of());
        LostArkNews.Maintenance past = new LostArkNews.Maintenance("/News/Notice/Views/3", "지난 점검", "https://x", NOW, NOW.minusSeconds(60), soon);
        LostArkNews.Maintenance next = new LostArkNews.Maintenance("/News/Notice/Views/4", "정기 점검", "https://x", NOW, soon.minusSeconds(60), soon);
        when(lostArk.news()).thenReturn(new LostArkNews(List.of(ending, openEnded), List.of(ending), List.of(past, next), List.of(), NOW, false));

        assertThat(agenda().items()).extracting(Agenda.Item::game, Agenda.Item::kind, Agenda.Item::title, Agenda.Item::detail, Agenda.Item::at, Agenda.Item::page)
                .containsExactly(
                        tuple("lostark", "maintenance", "정기 점검", null, soon.minusSeconds(60), "news"),
                        tuple("lostark", "event-end", "핫타임", null, soon, "news"),
                        tuple("lostark", "event-end", "핫타임", "보상 수령 기간", later, "news"));
    }

    @Test
    void givesOnlyTheGamesTheScreenKnows() {
        when(silverPalace.codesForPage()).thenReturn(codes("silverpalace", code("SILVERPALACE1214", "2026-12-21T16:00:00Z")));
        when(eternalReturn.codesForPage()).thenReturn(codes("eternalreturn", code("KGA26ESPORTS", "2026-11-27T15:00:00Z")));
        AgendaService service = new AgendaService(redeemCodes, blueArchive, eternalReturn, silverPalace, trickcal, broadcasts, broadcastProperties, futures, endgame,
                limbusRewards, limbusNews, silverPalaceRewards, lostArk, Clock.fixed(NOW, ZoneOffset.UTC));

        assertThat(service.agenda().items()).extracting(Agenda.Item::game).containsExactly("eternalreturn", "silverpalace");
        // 실버 팰리스가 생기기 전에 받아 둔 화면(아는 게임을 알려 주지 않는다)에는 그 일정을 주지 않는다
        assertThat(service.agenda(AgendaController.known(null)).items()).extracting(Agenda.Item::game).containsExactly("eternalreturn");
        assertThat(service.agenda(AgendaController.known("silverpalace,eternalreturn")).items()).extracting(Agenda.Item::game)
                .containsExactly("eternalreturn", "silverpalace");
        assertThat(service.agenda(AgendaController.known("silverpalace")).items()).extracting(Agenda.Item::title).containsExactly("SILVERPALACE1214");
        assertThat(service.agenda(java.util.Set.of()).items()).isEmpty();
        assertThat(service.agenda(java.util.Set.of()).generatedAt()).isEqualTo(NOW);
    }

    @Test
    void readsTheGamesAScreenKnows() {
        // 없거나 비어 있으면 예전 화면이 알던 게임 (실버 팰리스는 없다)
        for (String none : new String[] {null, "", "  "}) {
            assertThat(AgendaController.known(none)).isSameAs(AgendaController.BEFORE_GAMES_PARAM).doesNotContain("silverpalace")
                    .contains("genshin", "starrail", "zzz", "wuwa", "bluearchive", "ggst", "limbus", "eternalreturn", "maplestory");
        }
        assertThat(AgendaController.known("genshin, silverpalace ,,newgame")).containsExactlyInAnyOrder("genshin", "silverpalace", "newgame");
        // 게임 이름 모양이 아닌 칸은 버린다
        assertThat(AgendaController.known("SILVERPALACE,<script>,a,silver palace,\u0000,x1,ok")).containsExactly("ok");
        assertThat(AgendaController.known(",,,")).isEmpty();
        // 아주 긴 값은 앞의 40칸만 읽는다
        String many = java.util.stream.IntStream.range(0, 500).mapToObj(i -> "g" + "abcdefghijklmnopqrstuvwxyz".charAt(i % 26) + "abcdefghijklmnopqrstuvwxyz".charAt(i / 26))
                .collect(java.util.stream.Collectors.joining(","));
        assertThat(AgendaController.known(many)).hasSize(40);
        assertThat(AgendaController.known("x".repeat(100_000))).isEmpty();
    }

    @Test
    void silverPalaceTurnedOffIsSkipped() {
        when(silverPalace.codesForPage()).thenReturn(new RedeemCodes("silverpalace", true, List.of(), null, false));
        assertThat(agenda().items()).isEmpty();
    }

    @Test
    void lists_not_yet_fetched_are_skipped() {
        when(redeemCodes.codesForPage(Game.WUTHERING_WAVES)).thenReturn(
                new RedeemCodes("wuwa", true, List.of(code("WUWA40LIVE", "2026-11-29T15:00:00Z")), null, false));
        when(limbusRewards.rewards()).thenReturn(new LimbusRewardList(List.of(
                new LimbusRewardList.Reward("1#0", "보상", "광기", null, null, at("2026-12-03T01:00:00Z"), "공지", null)), null, false));
        when(futures.scheduleForPage()).thenReturn(null);
        when(endgame.schedule()).thenReturn(null);
        when(limbusNews.news()).thenReturn(null);

        assertThat(agenda().items()).isEmpty();
    }

    @Test
    void upcomingAndLiveBroadcasts() {
        when(broadcasts.list("genshin")).thenReturn(new BroadcastList("genshin", List.of(
                new Broadcast("genshin-7.3", "genshin", null, "7.3 버전 특별 방송", at("2026-12-04T12:00:00Z"), "https://youtu.be/x", null, CHECKED),
                // 1시간 전 시작: 방송 중
                new Broadcast("genshin-live", "genshin", null, "지금 하는 방송", at("2026-11-27T04:00:00Z"), null, null, CHECKED),
                // 시각을 모르는 방송과 끝난 방송은 없다
                new Broadcast("genshin-unknown", "genshin", null, "시간 미정", null, null, null, CHECKED),
                new Broadcast("genshin-7.2", "genshin", null, "7.2 버전 특별 방송", at("2026-10-23T12:00:00Z"), null, null, CHECKED)), CHECKED, false));

        assertThat(agenda().items()).extracting(Agenda.Item::id, Agenda.Item::kind, Agenda.Item::title, Agenda.Item::at, Agenda.Item::url, Agenda.Item::page)
                .containsExactly(
                        tuple("broadcast:genshin-live", "broadcast", "지금 하는 방송", at("2026-11-27T04:00:00Z"), null, "broadcasts"),
                        tuple("broadcast:genshin-7.3", "broadcast", "7.3 버전 특별 방송", at("2026-12-04T12:00:00Z"), "https://youtu.be/x", "broadcasts"));
    }

    @Test
    void broadcastsOffMeansNoBroadcastsAndNoLookups() {
        when(broadcastProperties.enabled()).thenReturn(false);
        assertThat(agenda().items()).isEmpty();
        verify(broadcasts, never()).list(any());
    }

    @Test
    void blueArchivePickupsAndRaids() {
        when(futures.scheduleForPage()).thenReturn(new FutureSchedule(List.of(
                // 진행 중인 이벤트: 모집이 12월 8일에 끝난다
                new FutureSchedule.Content("ev1", "팬데믹 해저드", "event", null, "rerun", at("2026-11-24T02:00:00Z"), at("2026-12-08T02:00:00Z"), true, false,
                        List.of(), List.of(pickup("세나(사복)", "2026-11-24T02:00:00Z", "2026-12-08T02:00:00Z"),
                                pickup("나구사", "2026-11-24T02:00:00Z", "2026-12-08T02:00:00Z"),
                                // 픽업이 아닌 학생(함께 나오는 지난 학생)과 이벤트 배포 학생(몰루로그는 픽업으로 적는다)은 뺀다
                                new FutureSchedule.Recruitment("fes", false, true, "미카", null, at("2026-11-24T02:00:00Z"), at("2026-12-08T02:00:00Z")),
                                new FutureSchedule.Recruitment("given", true, false, "치아키", null, at("2026-11-24T02:00:00Z"), at("2026-12-08T02:00:00Z")))),
                // 다가오는 이벤트 (아직 한국 공지가 없다): 모집 기간이 둘로 나뉜다
                new FutureSchedule.Content("ev2", "DIVE into OCEAN!", "event", null, "first", at("2026-12-08T02:00:00Z"), at("2026-12-22T02:00:00Z"), false, false,
                        List.of(), List.of(pickup("코코로", "2026-12-08T02:00:00Z", "2026-12-15T02:00:00Z"),
                                pickup("코토네", "2026-12-15T02:00:00Z", "2026-12-22T02:00:00Z"))),
                // 스포일러 이름은 보여 주지 않는다
                new FutureSchedule.Content("ev3", "최종편 5장", "main_story", null, "first", at("2026-12-10T02:00:00Z"), null, true, true,
                        List.of(), List.of(pickup("비밀 학생", "2026-12-10T02:00:00Z", "2026-12-24T02:00:00Z"))),
                // 총력전은 시작과 끝, 제약해제결전 같은 다른 레이드는 없다
                new FutureSchedule.Content("raid1", "비나", "raid", "elimination", "first", at("2026-12-01T02:00:00Z"), at("2026-12-07T19:00:00Z"), true, false,
                        List.of(), List.of()),
                new FutureSchedule.Content("raid0", "예로니무스", "raid", "total_assault", "first", at("2026-11-24T02:00:00Z"), at("2026-11-30T19:00:00Z"), true, false,
                        List.of(), List.of()),
                new FutureSchedule.Content("raid2", "세트의 분노", "raid", "unlimit", "first", at("2026-11-11T02:00:00Z"), at("2026-12-07T19:00:00Z"), false, false,
                        List.of(), List.of())), CHECKED, false));

        assertThat(agenda().items()).extracting(Agenda.Item::kind, Agenda.Item::title, Agenda.Item::detail, Agenda.Item::at, Agenda.Item::tentative)
                .containsExactly(
                        tuple("raid-end", "총력전 · 예로니무스", null, at("2026-11-30T19:00:00Z"), false),
                        tuple("raid-start", "대결전 · 비나", null, at("2026-12-01T02:00:00Z"), false),
                        tuple("pickup-end", "세나(사복) · 나구사", "팬데믹 해저드", at("2026-12-08T02:00:00Z"), false),
                        tuple("pickup-start", "코코로", "DIVE into OCEAN!", at("2026-12-08T02:00:00Z"), true),
                        tuple("pickup-start", "비밀 학생", null, at("2026-12-10T02:00:00Z"), false),
                        tuple("pickup-start", "코토네", "DIVE into OCEAN!", at("2026-12-15T02:00:00Z"), true));
        assertThat(agenda().items()).allSatisfy(item -> {
            assertThat(item.game()).isEqualTo("bluearchive");
            assertThat(item.page()).isEqualTo("futures");
        });
    }

    @Test
    void starRailEndgameSeasonsThatCloseSoon() {
        when(endgame.schedule()).thenReturn(new EndgameSchedule("starrail", List.of(
                new EndgameSchedule.Season("pf", "허구 이야기", "취상 작문", at("2026-10-18T20:00:00Z"), at("2026-11-29T20:00:00Z")),
                new EndgameSchedule.Season("moc", "혼돈의 기억", "적자생존", at("2026-11-01T20:00:00Z"), at("2026-12-13T20:00:00Z")),
                // 끝을 모르는 것, 아직 열리지 않은 것, 한 달 넘게 남은 것은 없다
                new EndgameSchedule.Season("aa", "이상 중재", "히든 스테이지", at("2026-11-10T23:00:03Z"), null),
                new EndgameSchedule.Season("pf", "허구 이야기", "허구의 이치화", at("2026-11-29T20:00:00Z"), at("2027-01-10T20:00:00Z")),
                new EndgameSchedule.Season("as", "종말의 환영", "항법과 어둠", at("2026-11-15T20:00:00Z"), at("2026-12-27T20:00:01Z"))), CHECKED, false));

        assertThat(agenda().items()).extracting(Agenda.Item::game, Agenda.Item::kind, Agenda.Item::title, Agenda.Item::detail, Agenda.Item::at, Agenda.Item::page)
                .containsExactly(
                        tuple("starrail", "endgame-end", "허구 이야기", "취상 작문", at("2026-11-29T20:00:00Z"), "checklist"),
                        tuple("starrail", "endgame-end", "혼돈의 기억", "적자생존", at("2026-12-13T20:00:00Z"), "checklist"));
    }

    @Test
    void silverPalaceRewardDeadlines() {
        when(silverPalaceRewards.rewards()).thenReturn(new SilverPalaceRewardList(List.of(
                new SilverPalaceRewardList.Reward("Ugkx_a", "mail", "Compensation", List.of("리액터 결정 ×300"), List.of(), null, null, at("2026-12-03T01:00:00Z"), null),
                new SilverPalaceRewardList.Reward("Ugkx_b", "code", "Code", List.of(), List.of("SPGIFT1"), null, null, at("2026-12-04T01:00:00Z"), null),
                // 기한을 모르는 글은 일정에 넣지 않는다
                new SilverPalaceRewardList.Reward("Ugkx_c", "mail", "Gift", List.of("온스 ×1"), List.of(), null, null, null, null)), CHECKED, false));
        assertThat(agenda().items()).extracting(Agenda.Item::id, Agenda.Item::game, Agenda.Item::kind, Agenda.Item::title, Agenda.Item::page)
                .containsExactly(tuple("reward:Ugkx_a", "silverpalace", "reward-end", "리액터 결정 ×300", "codes"),
                        tuple("reward:Ugkx_b", "silverpalace", "reward-end", "SPGIFT1", "codes"));
    }

    @Test
    void limbusRewardsAndDatedSchedule() {
        when(limbusRewards.rewards()).thenReturn(new LimbusRewardList(List.of(
                new LimbusRewardList.Reward("690#0", "정기 업데이트 오류 보상", "광기 ×1,000", null, null, at("2026-12-03T01:00:00Z"), "공지", "https://store.steampowered.com/x"),
                new LimbusRewardList.Reward("691#0", null, "광기 ×1,300", null, null, at("2027-02-01T01:00:00Z"), "공지", null)), CHECKED, false));
        when(limbusNews.news()).thenReturn(new LimbusNews(List.of(), List.of(), List.of(
                // 오늘 일정도 넣는다 (날짜만 안다), 어제 것은 없다
                new LimbusNews.Schedule(LocalDate.parse("2026-11-26"), null, "update", "정기 업데이트", List.of(), null),
                new LimbusNews.Schedule(LocalDate.parse("2026-11-27"), null, "event", "오늘 열리는 이벤트", List.of(), null),
                new LimbusNews.Schedule(LocalDate.parse("2026-12-03"), null, "identity", "신규 인격 특정 추출",
                        List.of("[000] 오트쿠튀르:: 르루주 B2F 타래둥지 그레고르", "[000] 오트쿠튀르:: 르누아르 B3F 건조장 이상"), "https://www.youtube.com/watch?v=x")),
                null, CHECKED, false));

        assertThat(agenda().items()).extracting(Agenda.Item::kind, Agenda.Item::title, Agenda.Item::detail, Agenda.Item::at, Agenda.Item::dateOnly, Agenda.Item::page)
                .containsExactly(
                        // 한국 시간 11월 27일 0시
                        tuple("schedule", "오늘 열리는 이벤트", null, at("2026-11-26T15:00:00Z"), true, "futures"),
                        tuple("schedule", "신규 인격 특정 추출", "[000] 오트쿠튀르:: 르루주 B2F 타래둥지 그레고르 · [000] 오트쿠튀르:: 르누아르 B3F 건조장 이상",
                                at("2026-12-02T15:00:00Z"), true, "futures"),
                        tuple("reward-end", "광기 ×1,000", "정기 업데이트 오류 보상", at("2026-12-03T01:00:00Z"), false, "luck"));
    }
}
