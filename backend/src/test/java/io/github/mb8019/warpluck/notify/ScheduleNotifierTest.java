package io.github.mb8019.warpluck.notify;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withNoContent;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import io.github.mb8019.warpluck.bluearchive.FutureSchedule;
import io.github.mb8019.warpluck.bluearchive.MollulogFutureService;
import io.github.mb8019.warpluck.endgame.EndgameSchedule;
import io.github.mb8019.warpluck.endgame.EndgameService;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(OutputCaptureExtension.class)
class ScheduleNotifierTest {

    private static final String WEBHOOK = "https://discord.test/api/webhooks/123/SECRET-TOKEN-xyz";
    private static final String STAR_RAIL_ROLE = "1489852486943506533";
    private static final String BLUE_ARCHIVE_ROLE = "1489852486943506777";
    private static final String ROLES = "starrail=" + STAR_RAIL_ROLE + ",bluearchive=" + BLUE_ARCHIVE_ROLE;
    private static final String SITE = "https://warpluck.example.com/";
    private static final ScheduleNotifyProperties BOTH = new ScheduleNotifyProperties(true, true, true);

    /** 혼돈의 기억: 2026/11/16 04:00 ~ 2026/12/28 03:59 (서버 시간 = UTC+8) → 한국 시간 12월 28일(월) 오전 4:59까지 */
    private static final EndgameSchedule.Season MEMORY = new EndgameSchedule.Season("moc", "혼돈의 기억", "칠흑의 잔음",
            Instant.parse("2026-11-15T20:00:00Z"), Instant.parse("2026-12-27T19:59:00Z"));
    /** 허구 이야기: 아직 2주 남았다 */
    private static final EndgameSchedule.Season FICTION = new EndgameSchedule.Season("pf", "허구 이야기", "취상 작문",
            Instant.parse("2026-11-29T20:00:00Z"), Instant.parse("2027-01-10T19:59:00Z"));
    /** 다음 혼돈의 기억: 아직 열리지 않았다 */
    private static final EndgameSchedule.Season NEXT_MEMORY = new EndgameSchedule.Season("moc", "혼돈의 기억", "내세로의 도하",
            Instant.parse("2026-12-27T20:00:00Z"), Instant.parse("2027-02-07T19:59:00Z"));
    /** 이상 중재: 다음 버전 점검(12월 30일(수) 오전 7:00, 한국 시간)까지 */
    private static final EndgameSchedule.Season ARBITRATION = new EndgameSchedule.Season("aa", "이상 중재", "히든 스테이지",
            Instant.parse("2026-11-18T03:00:00Z"), Instant.parse("2026-12-29T22:00:00Z"));
    /** 한국 시간 12월 27일(일) 오전 9시 5분: 혼돈의 기억이 끝나기 전날 아침 */
    private static final Instant DAY_BEFORE = Instant.parse("2026-12-27T00:05:00Z");

    /** 12월 1일(화) 오전 11:00 ~ 12월 15일(화) 오전 10:59 (한국 시간) */
    private static final Instant PICKUP_SINCE = Instant.parse("2026-12-01T02:00:00Z");
    private static final Instant PICKUP_UNTIL = Instant.parse("2026-12-15T01:59:00Z");

    private final List<String> bodies = new ArrayList<>();
    private final EndgameService endgame = mock(EndgameService.class);
    private final MollulogFutureService futures = mock(MollulogFutureService.class);
    private NotifiedNews notified;
    private MockRestServiceServer discord;
    private RestClient client;

    @BeforeEach
    void setUp() throws IOException {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                "jdbc:h2:mem:schedule-" + UUID.randomUUID() + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "");
        JdbcClient jdbc = JdbcClient.create(dataSource);
        // 실제 마이그레이션 SQL로 표를 만든다
        jdbc.sql(Files.readString(Path.of("src/main/resources/db/migration/V9__notified_news.sql"), StandardCharsets.UTF_8)).update();
        notified = new NotifiedNews(jdbc);
        RestClient.Builder builder = RestClient.builder();
        discord = MockRestServiceServer.bindTo(builder).build();
        client = builder.build();
    }

    private ScheduleNotifier notifier(Instant now) {
        return notifier(WEBHOOK, ROLES, SITE, BOTH, now);
    }

    private ScheduleNotifier notifier(String webhook, String roles, String site, ScheduleNotifyProperties properties, Instant now) {
        return new ScheduleNotifier(endgame, futures, notified, client,
                new CodeNotifyProperties(webhook, roles, site, "0 0/30 9-23 * * *", "Asia/Seoul", Duration.ofSeconds(1), null), properties,
                Clock.fixed(now, ZoneOffset.UTC), Duration.ZERO);
    }

    private void expectPost() {
        discord.expect(requestTo(WEBHOOK)).andExpect(request -> bodies.add(((MockClientHttpRequest) request).getBodyAsString()))
                .andRespond(withNoContent());
    }

    private JsonNode body(int index) {
        return JsonMapper.shared().readTree(bodies.get(index));
    }

    private static EndgameSchedule seasons(EndgameSchedule.Season... seasons) {
        return new EndgameSchedule("starrail", List.of(seasons), Instant.parse("2026-12-26T22:00:00Z"), false);
    }

    private static FutureSchedule.Recruitment recruit(String type, boolean pickup, boolean rerun, String student) {
        return new FutureSchedule.Recruitment(type, pickup, rerun, student, "10001", null, null);
    }

    private static FutureSchedule.Content content(String id, String name, boolean confirmed, boolean spoiler, Instant start, Instant end,
            FutureSchedule.Recruitment... recruitments) {
        return new FutureSchedule.Content(id, name, "event", null, "first", start, end, confirmed, spoiler, List.of(), List.of(recruitments));
    }

    private static FutureSchedule schedule(FutureSchedule.Content... contents) {
        return new FutureSchedule(List.of(contents), Instant.parse("2026-12-01T00:00:00Z"), false);
    }

    private static final FutureSchedule.Content HAZARD = content("evt-hazard", "팬데믹 해저드", true, false, PICKUP_SINCE, PICKUP_UNTIL,
            recruit("limited", true, false, "세나(사복)"), recruit("usual", true, false, "나구사"), recruit("usual", true, true, "미네"),
            // 픽업이 아닌 학생(페스에서 같이 나오는 지난 학생)과 이벤트 배포 학생은 알리지 않는다
            recruit("fes", false, true, "미카"), recruit("given", true, true, "배포 학생"));

    // ---- 스타레일 고난이도

    @Test
    void announcesAnOpenSeasonTheDayBeforeItEndsOnce() {
        expectPost();
        assertThat(notifier(DAY_BEFORE).announceEndgame(seasons(MEMORY, FICTION, NEXT_MEMORY, ARBITRATION))).isEqualTo(1);
        discord.verify();

        JsonNode body = body(0);
        assertThat(body.path("username").asString()).isEqualTo("워프럭");
        assertThat(body.path("content").asString()).isEqualTo("<@&" + STAR_RAIL_ROLE + "> 붕괴: 스타레일 혼돈의 기억 초기화가 다가왔어요");
        JsonNode embed = body.path("embeds").get(0);
        assertThat(embed.path("title").asString()).isEqualTo("혼돈의 기억 · 칠흑의 잔음");
        assertThat(embed.path("url").asString()).isEqualTo("https://warpluck.example.com/#starrail/checklist");
        assertThat(embed.path("color").asInt()).isEqualTo(0x9cc8f5);
        assertThat(embed.path("description").asString()).isEqualTo("**12월 28일(월) 오전 4:59까지**\n그 뒤에는 다음 기수로 바뀌어요.");
        assertThat(body.path("allowed_mentions").path("roles")).singleElement()
                .satisfies(role -> assertThat(role.asString()).isEqualTo(STAR_RAIL_ROLE));
        assertThat(body.path("allowed_mentions").path("parse").isEmpty()).isTrue();

        // 같은 기수는 다시 보내지 않는다 (서버를 다시 켜도: 기록이 DB에 있다)
        discord.reset();
        assertThat(notifier(DAY_BEFORE.plus(Duration.ofHours(6))).announceEndgame(seasons(MEMORY, FICTION, NEXT_MEMORY, ARBITRATION))).isZero();
        discord.verify();
        assertThat(notified.seen(ScheduleNotifier.ENDGAME_SOURCE)).containsExactly("moc@" + MEMORY.startsAt().getEpochSecond());
    }

    @Test
    void doesNotAnnounceSeasonsThatEndLaterAreNotOpenOrAreOver() {
        // 이틀 전 밤 11시 30분 (한국 시간 12월 26일): 아직 이르다
        assertThat(notifier(Instant.parse("2026-12-26T14:30:00Z")).announceEndgame(seasons(MEMORY, FICTION, NEXT_MEMORY, ARBITRATION))).isZero();
        // 끝난 뒤 (한국 시간 12월 28일 오전 9시): 끝난 기수도, 방금 열린 다음 기수도 알리지 않는다
        assertThat(notifier(Instant.parse("2026-12-28T00:05:00Z")).announceEndgame(seasons(MEMORY, FICTION, NEXT_MEMORY))).isZero();
        // 끝나는 때를 모르는 이상 중재 (다음 버전 날짜가 아직 없다)
        EndgameSchedule.Season open = new EndgameSchedule.Season("aa", "이상 중재", "히든 스테이지", ARBITRATION.startsAt(), null);
        assertThat(notifier(DAY_BEFORE).announceEndgame(seasons(open))).isZero();
        // 일정을 아직 받지 못했다
        assertThat(notifier(DAY_BEFORE).announceEndgame(new EndgameSchedule("starrail", List.of(MEMORY), null, false))).isZero();
        assertThat(notifier(DAY_BEFORE).announceEndgame(null)).isZero();
        discord.verify();
        assertThat(notified.seen(ScheduleNotifier.ENDGAME_SOURCE)).isEmpty();
    }

    @Test
    void waitsForMorningAndStillAnnouncesOnTheLastDayIfTheDayBeforeWasMissed() {
        // 전날 오전 8시 59분 (한국 시간): 밤에는 보내지 않는다
        assertThat(notifier(Instant.parse("2026-12-26T23:59:00Z")).announceEndgame(seasons(MEMORY))).isZero();
        discord.verify();
        // 이상 중재는 오전 7시에 끝나서 마지막 날 아침 9시에는 이미 끝났다: 전날에 보낸다
        expectPost();
        assertThat(notifier(Instant.parse("2026-12-29T00:05:00Z")).announceEndgame(seasons(ARBITRATION))).isEqualTo(1);
        discord.verify();
        JsonNode embed = body(0).path("embeds").get(0);
        assertThat(body(0).path("content").asString()).isEqualTo("<@&" + STAR_RAIL_ROLE + "> 붕괴: 스타레일 이상 중재 초기화가 다가왔어요");
        assertThat(embed.path("title").asString()).isEqualTo("이상 중재 · 히든 스테이지");
        assertThat(embed.path("description").asString())
                .isEqualTo("**12월 30일(수) 오전 7:00까지**\n버전 업데이트 점검이 시작되면 다음 회차로 바뀌어요.");
        discord.reset();

        // 전날 서버가 꺼져 있었으면, 저녁에 끝나는 기수는 마지막 날 첫 확인 때 보낸다
        EndgameSchedule.Season evening = new EndgameSchedule.Season("as", "종말의 환영", null, Instant.parse("2026-11-01T20:00:00Z"),
                Instant.parse("2026-12-30T12:00:00Z"));
        expectPost();
        assertThat(notifier(Instant.parse("2026-12-30T00:05:00Z")).announceEndgame(seasons(evening))).isEqualTo(1);
        discord.verify();
        // 기수 이름이 없으면 콘텐츠 이름만
        assertThat(body(1).path("embeds").get(0).path("title").asString()).isEqualTo("종말의 환영");
    }

    @Test
    void aRefusedMessageIsSentAgainNextTime(CapturedOutput output) {
        discord.expect(requestTo(WEBHOOK)).andRespond(withServerError());
        assertThat(notifier(DAY_BEFORE).announceEndgame(seasons(MEMORY))).isZero();
        discord.verify();
        assertThat(notified.seen(ScheduleNotifier.ENDGAME_SOURCE)).isEmpty();
        discord.reset();

        expectPost();
        assertThat(notifier(DAY_BEFORE.plus(Duration.ofMinutes(30))).announceEndgame(seasons(MEMORY))).isEqualTo(1);
        discord.verify();
        // 웹후크 주소(비밀값)는 로그에 남기지 않는다
        assertThat(output.getAll()).doesNotContain("SECRET-TOKEN").doesNotContain("discord.test");
    }

    @Test
    void withoutARoleOrSiteItSendsAPlainMessage() {
        expectPost();
        assertThat(notifier(WEBHOOK, null, null, BOTH, DAY_BEFORE).announceEndgame(seasons(MEMORY))).isEqualTo(1);
        discord.verify();
        JsonNode body = body(0);
        assertThat(body.path("content").asString()).isEqualTo("붕괴: 스타레일 혼돈의 기억 초기화가 다가왔어요");
        assertThat(body.path("embeds").get(0).has("url")).isFalse();
        assertThat(body.path("allowed_mentions").path("parse").isEmpty()).isTrue();
        assertThat(body.path("allowed_mentions").has("roles")).isFalse();
    }

    // ---- 블루 아카이브 모집

    @Test
    void groupsConfirmedPickupStudentsWithTheSameDates() {
        FutureSchedule.Content split = content("evt-split", "스포일러 이벤트", true, true, PICKUP_SINCE, PICKUP_UNTIL,
                new FutureSchedule.Recruitment("fes", true, false, "호시노(무장)", "10098", PICKUP_SINCE, PICKUP_UNTIL),
                new FutureSchedule.Recruitment("usual", true, true, "시로코", "10005", PICKUP_SINCE.plus(Duration.ofDays(7)), PICKUP_UNTIL));
        FutureSchedule.Content guess = content("evt-guess", "일본 서버 일정", false, false, PICKUP_SINCE, PICKUP_UNTIL,
                recruit("limited", true, false, "예상 학생"));
        FutureSchedule.Content none = content("raid-1", "총력전", true, false, PICKUP_SINCE, PICKUP_UNTIL);

        List<ScheduleNotifier.Pickup> pickups = ScheduleNotifier.pickups(schedule(HAZARD, split, guess, none));

        assertThat(pickups).extracting(ScheduleNotifier.Pickup::id).containsExactly(ScheduleNotifier.pickupId("evt-hazard", PICKUP_SINCE),
                ScheduleNotifier.pickupId("evt-split", PICKUP_SINCE), ScheduleNotifier.pickupId("evt-split", PICKUP_SINCE.plus(Duration.ofDays(7))));
        // 같은 일정·시작이면 늘 같은 열쇠, 일정이나 시작이 다르면 다른 열쇠
        assertThat(pickups.get(0).id()).isEqualTo(PICKUP_SINCE.getEpochSecond() + ":" + Integer.toHexString("evt-hazard".hashCode()));
        assertThat(pickups).extracting(ScheduleNotifier.Pickup::id).doesNotHaveDuplicates();
        assertThat(pickups.get(0).students()).containsExactly(new ScheduleNotifier.Student("세나(사복)", "한정 신규"),
                new ScheduleNotifier.Student("나구사", "신규"), new ScheduleNotifier.Student("미네", "복각"));
        assertThat(pickups.get(0).event()).isEqualTo("팬데믹 해저드");
        assertThat(pickups.get(0).since()).isEqualTo(PICKUP_SINCE);
        assertThat(pickups.get(0).until()).isEqualTo(PICKUP_UNTIL);
        // 스포일러 이벤트는 이름을 적지 않는다
        assertThat(pickups.get(1).event()).isNull();
        assertThat(pickups.get(1).students()).containsExactly(new ScheduleNotifier.Student("호시노(무장)", "페스 신규"));
        // 일정을 받지 못했으면 알릴 것도 없다
        assertThat(ScheduleNotifier.pickups(new FutureSchedule(List.of(HAZARD), null, false))).isEmpty();
        assertThat(ScheduleNotifier.pickups(null)).isEmpty();
    }

    @Test
    void announcesAPickupWhenItOpensAndAgainTheDayBeforeItEnds() {
        List<ScheduleNotifier.Pickup> pickups = ScheduleNotifier.pickups(schedule(HAZARD));
        // 시작 전에는 보내지 않는다
        assertThat(notifier(PICKUP_SINCE.minus(Duration.ofMinutes(25))).announcePickups(pickups)).isZero();
        discord.verify();

        // 시작한 뒤 첫 확인 (오전 11시 5분)
        expectPost();
        assertThat(notifier(PICKUP_SINCE.plus(Duration.ofMinutes(5))).announcePickups(pickups)).isEqualTo(1);
        discord.verify();
        JsonNode body = body(0);
        assertThat(body.path("content").asString())
                .isEqualTo("<@&" + BLUE_ARCHIVE_ROLE + "> 블루 아카이브 새 모집이 열려요: 세나\\(사복\\) · 나구사 · 미네");
        JsonNode embed = body.path("embeds").get(0);
        assertThat(embed.path("title").asString()).isEqualTo("팬데믹 해저드");
        assertThat(embed.path("url").asString()).isEqualTo("https://warpluck.example.com/#bluearchive/futures");
        assertThat(embed.path("color").asInt()).isEqualTo(0x49c5ff);
        assertThat(embed.path("description").asString())
                .isEqualTo("**세나\\(사복\\)** 한정 신규\n**나구사** 신규\n**미네** 복각\n"
                        + "12월 1일(화) 오전 11:00부터 12월 15일(화) 오전 10:59까지\n점검이 있는 날은 점검이 끝난 뒤에 열려요.");
        assertThat(body.path("allowed_mentions").path("roles")).singleElement()
                .satisfies(role -> assertThat(role.asString()).isEqualTo(BLUE_ARCHIVE_ROLE));
        discord.reset();

        // 그 뒤로는 조용하다가
        assertThat(notifier(PICKUP_SINCE.plus(Duration.ofHours(3))).announcePickups(pickups)).isZero();
        assertThat(notifier(Instant.parse("2026-12-13T05:00:00Z")).announcePickups(pickups)).isZero();
        discord.verify();

        // 끝나기 전날 아침 9시에 한 번 더
        expectPost();
        assertThat(notifier(Instant.parse("2026-12-14T00:05:00Z")).announcePickups(pickups)).isEqualTo(1);
        discord.verify();
        assertThat(body(1).path("content").asString())
                .isEqualTo("<@&" + BLUE_ARCHIVE_ROLE + "> 블루 아카이브 모집 마감이 다가왔어요: 세나\\(사복\\) · 나구사 · 미네");
        assertThat(body(1).path("embeds").get(0).path("title").asString()).isEqualTo("팬데믹 해저드 마감 임박");
        assertThat(body(1).path("embeds").get(0).path("description").asString())
                .isEqualTo("**세나\\(사복\\)** 한정 신규\n**나구사** 신규\n**미네** 복각\n12월 15일(화) 오전 10:59까지");
        discord.reset();

        assertThat(notifier(Instant.parse("2026-12-14T06:00:00Z")).announcePickups(pickups)).isZero();
        assertThat(notifier(Instant.parse("2026-12-15T00:05:00Z")).announcePickups(pickups)).isZero();
        // 끝난 뒤
        assertThat(notifier(Instant.parse("2026-12-15T02:05:00Z")).announcePickups(pickups)).isZero();
        discord.verify();
        String id = ScheduleNotifier.pickupId("evt-hazard", PICKUP_SINCE);
        assertThat(notified.seen(ScheduleNotifier.PICKUP_SOURCE)).containsExactlyInAnyOrder(id + "#start", id + "#ending");
    }

    @Test
    void aServerStartedLateSkipsTheStartButStillAnnouncesTheEnd() {
        List<ScheduleNotifier.Pickup> pickups = ScheduleNotifier.pickups(schedule(HAZARD));
        // 시작하고 이틀 뒤에 처음 켠 서버: 지난 시작은 알리지 않는다
        assertThat(notifier(PICKUP_SINCE.plus(Duration.ofDays(2))).announcePickups(pickups)).isZero();
        discord.verify();
        expectPost();
        assertThat(notifier(Instant.parse("2026-12-14T00:05:00Z")).announcePickups(pickups)).isEqualTo(1);
        discord.verify();
        assertThat(body(0).path("content").asString()).contains("모집 마감이 다가왔어요");
    }

    @Test
    void anOpeningAtNightIsAnnouncedInTheMorningAndAShortPickupIsAnnouncedOnce() {
        // 새벽 2시(한국 시간)에 시작해서 다음 날 오전 10시에 끝나는 모집
        Instant since = Instant.parse("2026-12-01T17:00:00Z");
        Instant until = Instant.parse("2026-12-03T01:00:00Z");
        List<ScheduleNotifier.Pickup> pickups = ScheduleNotifier.pickups(schedule(
                content("evt-short", "짧은 모집", true, false, since, until, recruit("usual", true, false, "유우카"))));
        assertThat(notifier(since.plus(Duration.ofMinutes(5))).announcePickups(pickups)).isZero();
        discord.verify();
        expectPost();
        assertThat(notifier(Instant.parse("2026-12-02T00:05:00Z")).announcePickups(pickups)).isEqualTo(1);
        discord.verify();
        assertThat(body(0).path("content").asString()).isEqualTo("<@&" + BLUE_ARCHIVE_ROLE + "> 블루 아카이브 새 모집이 열려요: 유우카");
        assertThat(body(0).path("embeds").get(0).path("description").asString())
                .isEqualTo("**유우카** 신규\n12월 2일(수) 오전 2:00부터 12월 3일(목) 오전 10:00까지\n점검이 있는 날은 점검이 끝난 뒤에 열려요.");
        discord.reset();
        // 시작 알림에 기한이 적혀 있어서 마감 알림을 따로 보내지 않는다
        assertThat(notifier(Instant.parse("2026-12-02T03:00:00Z")).announcePickups(pickups)).isZero();
        discord.verify();
        String id = ScheduleNotifier.pickupId("evt-short", since);
        assertThat(notified.seen(ScheduleNotifier.PICKUP_SOURCE)).containsExactlyInAnyOrder(id + "#start", id + "#ending");
    }

    @Test
    void aLongScheduleIdFromMollulogStillFitsTheRecordAndIsNotSentTwice() {
        // 몰루로그의 실제 일정 번호는 길다: 그대로 "…:시작#ending"으로 적으면 40자 칸을 넘어 적지 못하고, 확인할 때마다 다시 보내게 된다
        String longId = "natsuzora-no-yakusoku-rerun-and-some-more-words";
        List<ScheduleNotifier.Pickup> pickups = ScheduleNotifier.pickups(schedule(
                content(longId, "여름 하늘의 프로미스", true, false, PICKUP_SINCE, PICKUP_UNTIL, recruit("limited", true, true, "세이아(수영복)"))));
        assertThat(pickups).singleElement().satisfies(
                pickup -> assertThat(pickup.id().length() + "#ending".length()).isLessThanOrEqualTo(ScheduleNotifier.MAX_KEY));

        expectPost();
        assertThat(notifier(PICKUP_SINCE.plus(Duration.ofMinutes(5))).announcePickups(pickups)).isEqualTo(1);
        discord.verify();
        discord.reset();
        // 다음 확인 때 다시 보내지 않는다 (실제 표와 같은 길이 제한으로 적었다)
        assertThat(notifier(PICKUP_SINCE.plus(Duration.ofMinutes(35))).announcePickups(pickups)).isZero();
        discord.verify();
        expectPost();
        assertThat(notifier(Instant.parse("2026-12-14T00:05:00Z")).announcePickups(pickups)).isEqualTo(1);
        discord.verify();
        discord.reset();
        assertThat(notifier(Instant.parse("2026-12-14T00:35:00Z")).announcePickups(pickups)).isZero();
        discord.verify();
        assertThat(notified.seen(ScheduleNotifier.PICKUP_SOURCE)).hasSize(2).allSatisfy(key -> assertThat(key.length()).isLessThanOrEqualTo(40));

        // 적을 수 없는 열쇠로는 아예 보내지 않는다
        ScheduleNotifier.Pickup unrecordable = new ScheduleNotifier.Pickup("x".repeat(34), pickups.get(0).students(), null, PICKUP_SINCE, PICKUP_UNTIL);
        assertThat(notifier(PICKUP_SINCE.plus(Duration.ofMinutes(5))).announcePickups(List.of(unrecordable))).isZero();
        discord.verify();
    }

    @Test
    void namesFromOutsideCannotMentionOrFormatAndLongListsAreCut() {
        List<FutureSchedule.Recruitment> many = new ArrayList<>();
        many.add(recruit("usual", true, false, "@everyone **굵게** [링크](https://evil.test)"));
        for (int i = 1; i <= 9; i++) {
            many.add(recruit("premium_dash", true, false, "학생" + i));
        }
        List<ScheduleNotifier.Pickup> pickups = ScheduleNotifier.pickups(schedule(
                content("evt-many", "  ", true, false, PICKUP_SINCE, null, many.toArray(FutureSchedule.Recruitment[]::new))));
        expectPost();
        assertThat(notifier(PICKUP_SINCE.plus(Duration.ofMinutes(5))).announcePickups(pickups)).isEqualTo(1);
        discord.verify();
        JsonNode body = body(0);
        assertThat(body.path("content").asString())
                .startsWith("<@&" + BLUE_ARCHIVE_ROLE + "> 블루 아카이브 새 모집이 열려요: @everyone \\*\\*굵게\\*\\* \\[링크\\]\\(https://evil.test\\) · 학생1")
                .endsWith("학생7 외 2명");
        // 정해 둔 역할만 부른다
        assertThat(body.path("allowed_mentions").path("parse").isEmpty()).isTrue();
        assertThat(body.path("allowed_mentions").path("roles")).hasSize(1);
        JsonNode embed = body.path("embeds").get(0);
        // 이벤트 이름이 없으면 "학생 모집", 끝나는 때를 모르면 언제부터인지만 적는다
        assertThat(embed.path("title").asString()).isEqualTo("학생 모집");
        assertThat(embed.path("description").asString()).startsWith("**@everyone \\*\\*굵게\\*\\* \\[링크\\]\\(https://evil.test\\)** 신규\n**학생1**\n")
                .endsWith("**학생7**\n외 2명\n12월 1일(화) 오전 11:00부터\n점검이 있는 날은 점검이 끝난 뒤에 열려요.");
    }

    // ---- 블루 아카이브 총력전·대결전

    /** 대결전 비나: 12월 1일(화) 오전 11:00 ~ 12월 8일(화) 오전 4:00 (한국 시간) */
    private static final Instant RAID_SINCE = Instant.parse("2026-12-01T02:00:00Z");
    private static final Instant RAID_UNTIL = Instant.parse("2026-12-07T19:00:00Z");

    private static FutureSchedule.Content raid(String id, String name, String raidType, boolean confirmed, Instant start, Instant end) {
        return new FutureSchedule.Content(id, name, "raid", raidType, "first", start, end, confirmed, false, List.of(), List.of());
    }

    private static final FutureSchedule.Content BINAH = raid("gl_elimination_36", "비나", "elimination", true, RAID_SINCE, RAID_UNTIL);

    @Test
    void picksConfirmedTotalAssaultsAndGrandAssaultsOnly() {
        List<ScheduleNotifier.Raid> raids = ScheduleNotifier.raids(schedule(
                raid("gl_total_assault_89", "페로로지라", "total_assault", true, Instant.parse("2026-12-15T02:00:00Z"), Instant.parse("2026-12-21T19:00:00Z")),
                BINAH,
                // 제약해제결전, 일본 서버 일정으로 본 예상 회차, 시작을 모르는 회차, 레이드가 아닌 일정은 알리지 않는다
                raid("gl_unlimit_29", "세트의 분노", "unlimit", true, RAID_SINCE, RAID_UNTIL),
                raid("gl_total_assault_90", "드럼통 게", "total_assault", false, Instant.parse("2027-01-12T02:00:00Z"), Instant.parse("2027-01-18T19:00:00Z")),
                raid("gl_total_assault_91", "악몽 열차", "total_assault", true, null, null),
                raid("gl_total_assault_92", " ", "total_assault", true, RAID_SINCE, RAID_UNTIL),
                HAZARD));
        assertThat(raids).extracting(ScheduleNotifier.Raid::kind, ScheduleNotifier.Raid::boss)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("총력전", "페로로지라"), org.assertj.core.groups.Tuple.tuple("대결전", "비나"));
        assertThat(raids.get(1).id()).isEqualTo(ScheduleNotifier.pickupId("gl_elimination_36", RAID_SINCE));
        assertThat(raids.get(1).until()).isEqualTo(RAID_UNTIL);
        assertThat(ScheduleNotifier.raids(new FutureSchedule(List.of(BINAH), null, false))).isEmpty();
        assertThat(ScheduleNotifier.raids(null)).isEmpty();
    }

    @Test
    void announcesARaidWhenItStartsAndAgainTheDayBeforeItEnds() {
        List<ScheduleNotifier.Raid> raids = ScheduleNotifier.raids(schedule(BINAH));
        // 시작 전에는 보내지 않는다
        assertThat(notifier(RAID_SINCE.minus(Duration.ofMinutes(25))).announceRaids(raids)).isZero();
        discord.verify();

        // 시작한 뒤 첫 확인 (오전 11시 5분)
        expectPost();
        assertThat(notifier(RAID_SINCE.plus(Duration.ofMinutes(5))).announceRaids(raids)).isEqualTo(1);
        discord.verify();
        JsonNode body = body(0);
        assertThat(body.path("content").asString()).isEqualTo("<@&" + BLUE_ARCHIVE_ROLE + "> 블루 아카이브 대결전이 시작됐어요: 비나");
        JsonNode embed = body.path("embeds").get(0);
        assertThat(embed.path("title").asString()).isEqualTo("대결전 · 비나");
        assertThat(embed.path("url").asString()).isEqualTo("https://warpluck.example.com/#bluearchive/futures");
        assertThat(embed.path("color").asInt()).isEqualTo(0x49c5ff);
        assertThat(embed.path("description").asString()).isEqualTo("**12월 1일(화) 오전 11:00부터 12월 8일(화) 오전 4:00까지**");
        assertThat(body.path("allowed_mentions").path("roles")).singleElement()
                .satisfies(role -> assertThat(role.asString()).isEqualTo(BLUE_ARCHIVE_ROLE));
        discord.reset();

        // 그 뒤로는 조용하다가 (끝나는 날 이틀 전 아침에도 아직)
        assertThat(notifier(RAID_SINCE.plus(Duration.ofHours(3))).announceRaids(raids)).isZero();
        assertThat(notifier(Instant.parse("2026-12-06T00:05:00Z")).announceRaids(raids)).isZero();
        discord.verify();

        // 끝나기 전날(12월 7일 월요일) 아침 9시에 한 번 더: 8일 새벽 4시에 끝난다
        expectPost();
        assertThat(notifier(Instant.parse("2026-12-07T00:05:00Z")).announceRaids(raids)).isEqualTo(1);
        discord.verify();
        assertThat(body(1).path("content").asString()).isEqualTo("<@&" + BLUE_ARCHIVE_ROLE + "> 블루 아카이브 대결전 마감이 다가왔어요: 비나");
        assertThat(body(1).path("embeds").get(0).path("title").asString()).isEqualTo("대결전 · 비나 마감 임박");
        assertThat(body(1).path("embeds").get(0).path("description").asString()).isEqualTo("**12월 8일(화) 오전 4:00까지**");
        discord.reset();

        assertThat(notifier(Instant.parse("2026-12-07T12:00:00Z")).announceRaids(raids)).isZero();
        // 끝난 뒤
        assertThat(notifier(Instant.parse("2026-12-08T00:05:00Z")).announceRaids(raids)).isZero();
        discord.verify();
        String id = ScheduleNotifier.pickupId("gl_elimination_36", RAID_SINCE);
        assertThat(notified.seen(ScheduleNotifier.RAID_SOURCE)).containsExactlyInAnyOrder(id + "#start", id + "#ending");
        // 모집 알림과 따로 적는다
        assertThat(notified.seen(ScheduleNotifier.PICKUP_SOURCE)).isEmpty();
    }

    @Test
    void aRaidStartingAtNightIsAnnouncedInTheMorningAndALateServerOnlySendsTheEnding() {
        // 새벽 2시(한국 시간)에 시작하는 총력전
        Instant since = Instant.parse("2026-12-14T17:00:00Z");
        Instant until = Instant.parse("2026-12-21T19:00:00Z");
        List<ScheduleNotifier.Raid> raids = ScheduleNotifier.raids(schedule(raid("gl_total_assault_89", "페로로지라", "total_assault", true, since, until)));
        assertThat(notifier(since.plus(Duration.ofMinutes(5))).announceRaids(raids)).isZero();
        discord.verify();
        expectPost();
        assertThat(notifier(Instant.parse("2026-12-15T00:05:00Z")).announceRaids(raids)).isEqualTo(1);
        discord.verify();
        assertThat(body(0).path("content").asString()).isEqualTo("<@&" + BLUE_ARCHIVE_ROLE + "> 블루 아카이브 총력전이 시작됐어요: 페로로지라");
        discord.reset();

        // 시작하고 이틀 뒤에 처음 켠 서버(새 DB)는 지난 시작을 알리지 않고 마감만 알린다
        List<ScheduleNotifier.Raid> late = ScheduleNotifier.raids(schedule(BINAH));
        assertThat(notifier(RAID_SINCE.plus(Duration.ofDays(2))).announceRaids(late)).isZero();
        discord.verify();
        expectPost();
        assertThat(notifier(Instant.parse("2026-12-07T00:05:00Z")).announceRaids(late)).isEqualTo(1);
        discord.verify();
        assertThat(body(1).path("content").asString()).contains("대결전 마감이 다가왔어요");
    }

    @Test
    void aRefusedRaidMessageIsSentAgainAndBossNamesCannotMention() {
        List<ScheduleNotifier.Raid> raids = ScheduleNotifier.raids(schedule(
                raid("gl_elimination_99", "@everyone **비나**", "elimination", true, RAID_SINCE, RAID_UNTIL)));
        discord.expect(requestTo(WEBHOOK)).andRespond(withServerError());
        assertThat(notifier(RAID_SINCE.plus(Duration.ofMinutes(5))).announceRaids(raids)).isZero();
        discord.verify();
        discord.reset();
        assertThat(notified.seen(ScheduleNotifier.RAID_SOURCE)).isEmpty();
        expectPost();
        assertThat(notifier(RAID_SINCE.plus(Duration.ofMinutes(35))).announceRaids(raids)).isEqualTo(1);
        discord.verify();
        JsonNode body = body(0);
        // 글자는 그대로 두되 서식은 풀어 적고, 정해 둔 역할만 부른다 (@everyone은 부르지 않는다)
        assertThat(body.path("content").asString()).isEqualTo("<@&" + BLUE_ARCHIVE_ROLE + "> 블루 아카이브 대결전이 시작됐어요: @everyone \\*\\*비나\\*\\*");
        assertThat(body.path("allowed_mentions").path("parse").isEmpty()).isTrue();
        assertThat(body.path("allowed_mentions").path("roles")).hasSize(1);
    }

    @Test
    void raidAlertsHaveTheirOwnSwitchAndReadTheScheduleOnce() {
        // 한국 시간 12월 7일(월) 오전 9시 5분: 대결전은 내일 새벽에 끝나고, 모집은 일주일 남았다
        Instant now = Instant.parse("2026-12-07T00:05:00Z");
        when(futures.schedule()).thenReturn(schedule(BINAH, HAZARD));
        // 총력전·대결전만 끈 서버는 대결전을 알리지 않는다
        assertThat(notifier(WEBHOOK, ROLES, SITE, new ScheduleNotifyProperties(false, true, false), now).check()).isZero();
        discord.verify();
        // 총력전·대결전만 켠 서버
        expectPost();
        assertThat(notifier(WEBHOOK, ROLES, SITE, new ScheduleNotifyProperties(false, false, true), now).check()).isEqualTo(1);
        discord.verify();
        assertThat(body(0).path("content").asString()).contains("대결전 마감이 다가왔어요");
        discord.reset();
        // 모집과 둘 다 켜도 미래시는 한 번만 읽는다
        clearInvocations(futures);
        assertThat(notifier(WEBHOOK, ROLES, SITE, new ScheduleNotifyProperties(false, true, true), now.plus(Duration.ofMinutes(30))).check()).isZero();
        verify(futures, times(1)).schedule();
        verify(endgame, never()).schedule();
    }

    // ---- 확인 (받아 둔 일정을 읽어서 알린다)

    @Test
    void checkReadsBothSchedulesAndHonorsTheSwitches() {
        // 한국 시간 12월 14일(월) 오전 9시 5분: 모집은 내일 끝나고, 이 기수는 내일 새벽에 끝난다
        Instant now = Instant.parse("2026-12-14T00:05:00Z");
        EndgameSchedule.Season ending = new EndgameSchedule.Season("pf", "허구 이야기", "취상 작문", Instant.parse("2026-11-01T20:00:00Z"),
                Instant.parse("2026-12-14T19:59:00Z"));
        when(endgame.schedule()).thenReturn(seasons(ending));
        when(futures.schedule()).thenReturn(schedule(HAZARD));

        // 둘 다 끄면 일정을 읽지도 않는다
        assertThat(notifier(WEBHOOK, ROLES, SITE, new ScheduleNotifyProperties(false, false, false), now).check()).isZero();
        // 웹후크가 없어도
        assertThat(notifier(" ", ROLES, SITE, BOTH, now).check()).isZero();
        verify(endgame, never()).schedule();
        verify(futures, never()).schedule();

        // 모집 알림만 켠 서버
        expectPost();
        assertThat(notifier(WEBHOOK, ROLES, SITE, new ScheduleNotifyProperties(false, true, false), now).check()).isEqualTo(1);
        discord.verify();
        assertThat(body(0).path("content").asString()).contains("블루 아카이브 모집 마감이 다가왔어요");
        verify(endgame, never()).schedule();
        discord.reset();

        // 둘 다 켠 서버: 모집은 이미 보냈고 고난이도만 보낸다
        expectPost();
        assertThat(notifier(now.plus(Duration.ofMinutes(30))).check()).isEqualTo(1);
        discord.verify();
        assertThat(body(1).path("content").asString()).contains("허구 이야기 초기화가 다가왔어요");
        discord.reset();
        assertThat(notifier(now.plus(Duration.ofHours(1))).check()).isZero();
        discord.verify();
    }

    @Test
    void aFailingScheduleDoesNotStopTheTask(CapturedOutput output) {
        when(endgame.schedule()).thenThrow(new IllegalStateException("https://secret.example/token"));
        notifier(DAY_BEFORE).scheduled();
        assertThat(output.getAll()).contains("discord schedule notification failed: IllegalStateException").doesNotContain("secret.example");
    }

    @Test
    void registersATaskOnlyWhenThereIsSomethingToSendAndFallsBackOnABadCron() {
        ScheduledTaskRegistrar on = new ScheduledTaskRegistrar();
        notifier(DAY_BEFORE).configureTasks(on);
        assertThat(on.getTriggerTaskList()).hasSize(1);

        ScheduledTaskRegistrar off = new ScheduledTaskRegistrar();
        notifier(WEBHOOK, ROLES, SITE, new ScheduleNotifyProperties(false, false, false), DAY_BEFORE).configureTasks(off);
        notifier(null, ROLES, SITE, BOTH, DAY_BEFORE).configureTasks(off);
        assertThat(off.getTriggerTaskList()).isEmpty();

        ScheduleNotifier badCron = new ScheduleNotifier(endgame, futures, notified, client,
                new CodeNotifyProperties(WEBHOOK, ROLES, SITE, "every morning", "Mars/Olympus", Duration.ofSeconds(1), null), BOTH,
                Clock.fixed(DAY_BEFORE, ZoneOffset.UTC), Duration.ZERO);
        assertThat(badCron.cron()).isEqualTo(CodeNotifier.DEFAULT_CRON);
        ScheduledTaskRegistrar fallback = new ScheduledTaskRegistrar();
        badCron.configureTasks(fallback);
        assertThat(fallback.getTriggerTaskList()).hasSize(1);
    }
}
