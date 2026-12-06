package io.github.mb8019.warpluck.notify;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.scheduling.config.TriggerTask;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.scheduling.support.CronTrigger;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import io.github.mb8019.warpluck.bluearchive.FutureSchedule;
import io.github.mb8019.warpluck.bluearchive.MollulogFutureService;
import io.github.mb8019.warpluck.endgame.EndgameSchedule;
import io.github.mb8019.warpluck.endgame.EndgameService;

/**
 * 게임 일정의 "곧 끝나요·시작했어요"를 리딤코드 알림과 같은 디스코드 웹후크로 알린다 (사이트의 "오늘 한눈에"에 나오는 일정 중 일부).
 * <ul>
 * <li>스타레일 고난이도 콘텐츠(혼돈의 기억·허구 이야기·종말의 환영·이상 중재): 지금 열린 기수가 끝나기 하루 전(이나 그날)에 한 번.
 * "@스타레일 붕괴: 스타레일 혼돈의 기억 초기화가 다가왔어요" + 기수 이름·끝나는 때
 * <li>블루 아카이브 모집: 한국 공지로 확정된 픽업 모집이 열리면 한 번(열리고 START_WINDOW 안에만: 늦게 켠 서버가 지난 모집을
 * 부르지 않게), 끝나기 하루 전(이나 그날)에 한 번. 기간이 같은 학생끼리 한 글로 묶는다. 일본 서버 일정으로 본 예상 모집과
 * 이벤트 배포 학생은 알리지 않는다. 모집은 보통 점검이 끝난 뒤에 열리는데 일정에는 점검 시작 시각이 적혀 있어서,
 * "시작됐어요" 대신 날짜를 적고 "점검이 끝난 뒤에 열려요"를 덧붙인다
 * <li>블루 아카이브 총력전·대결전: 한국 공지로 확정된 회차가 시작되면 한 번(시작하고 START_WINDOW 안에만), 끝나기 하루 전(이나 그날)에 한 번.
 * "@블루 아카이브 블루 아카이브 총력전이 시작됐어요: 페로로지라" + 기간. 제약해제결전과 일본 서버 일정으로 본 예상 회차는 알리지 않는다
 * <li>리딤코드 알림과 같은 때(warpluck.notify.cron)에 확인한다. 밤(0시~9시, 한국 시간)에는 보내지 않고 아침 9시가 지나 처음 확인할 때 보낸다
 * <li>일정마다 한 번만 보낸다 (DB에 기억해서 서버를 다시 켜도 또 보내지 않는다)
 * <li>디스코드가 받지 못하면 알린 것으로 치지 않아서 다음 확인 때 다시 보낸다
 * </ul>
 */
@Component
public class ScheduleNotifier implements SchedulingConfigurer {

    private static final Logger log = LoggerFactory.getLogger(ScheduleNotifier.class);
    static final String ENDGAME_SOURCE = "starrail-endgame";
    static final String PICKUP_SOURCE = "bluearchive-pickup";
    static final String RAID_SOURCE = "bluearchive-raid";
    static final int QUIET_UNTIL_HOUR = 9;
    /** 모집 시작 알림은 시작하고 이만큼 안에만 보낸다 */
    static final Duration START_WINDOW = Duration.ofDays(1);
    private static final String STAR_RAIL = "starrail";
    private static final String BLUE_ARCHIVE = "bluearchive";
    /** 리딤코드 알림과 같은 게임 색 */
    private static final int STAR_RAIL_COLOR = 0x9cc8f5;
    private static final int BLUE_ARCHIVE_COLOR = 0x49c5ff;
    /** 이상 중재 (버전 업데이트 점검이 시작되면 끝난다) */
    private static final String ARBITRATION = "aa";
    private static final DateTimeFormatter MINUTE = DateTimeFormatter.ofPattern("M월 d일(E) a h:mm", Locale.KOREAN);
    private static final int MAX_TEXT = 120;
    /** 알린 일정을 적어 두는 칸(notified_news.item_id)의 길이. 넘는 열쇠는 적을 수 없어서(같은 알림을 되풀이하게 된다) 보내지 않는다 */
    static final int MAX_KEY = 40;
    /** 이벤트 배포 학생 (모집으로 얻는 학생이 아니다) */
    private static final String GIVEN = "given";
    /** 한 글에 적는 학생 수 (복각이 많은 모집도 예닐곱 명이다) */
    private static final int MAX_STUDENTS = 8;

    /** 보내는 글: 모집 시작, 마감 임박 */
    private enum Kind { START, ENDING }

    /**
     * 기간이 같은 픽업 학생 한 묶음
     *
     * @param id       한 번만 알리는 데 쓰는 열쇠 (pickupId: 시작 시각과 일정 번호의 해시)
     * @param students 학생 이름과 모집 종류 ("한정 신규", 없으면 null)
     * @param event    같이 열리는 이벤트 이름 (스포일러면 null)
     * @param until    끝나는 때 (모르면 null: 마감 알림을 보내지 않는다)
     */
    record Pickup(String id, List<Student> students, String event, Instant since, Instant until) {
    }

    record Student(String name, String label) {
    }

    /**
     * 총력전·대결전 한 회차
     *
     * @param id    한 번만 알리는 데 쓰는 열쇠 (pickupId와 같은 꼴: 시작 시각과 일정 번호의 해시)
     * @param kind  총력전, 대결전
     * @param boss  보스 이름 (몰루로그의 일정 이름)
     * @param until 끝나는 때 (모르면 null: 마감 알림을 보내지 않는다)
     */
    record Raid(String id, String kind, String boss, Instant since, Instant until) {
    }

    private final EndgameService endgame;
    private final MollulogFutureService futures;
    private final NotifiedNews notified;
    private final DiscordWebhook webhook;
    private final CodeNotifyProperties notify;
    private final ScheduleNotifyProperties properties;
    private final Clock clock;
    private final Duration pause;
    private final Map<String, String> roles;

    @Autowired
    public ScheduleNotifier(EndgameService endgame, MollulogFutureService futures, NotifiedNews notified, RestClient notifyRestClient,
            CodeNotifyProperties notify, ScheduleNotifyProperties properties) {
        this(endgame, futures, notified, notifyRestClient, notify, properties, Clock.systemUTC(), CodeNotifier.PAUSE);
    }

    ScheduleNotifier(EndgameService endgame, MollulogFutureService futures, NotifiedNews notified, RestClient restClient,
            CodeNotifyProperties notify, ScheduleNotifyProperties properties, Clock clock, Duration pause) {
        this.endgame = endgame;
        this.futures = futures;
        this.notified = notified;
        this.webhook = new DiscordWebhook(restClient, notify.discordWebhookUrl());
        this.notify = notify;
        this.properties = properties;
        this.clock = clock;
        this.pause = pause;
        this.roles = CodeNotifier.roles(notify.discordRoles()).ids();
    }

    private boolean enabled() {
        return notify.enabled() && properties.any();
    }

    /** 리딤코드 알림과 같은 때에 확인한다. 시각·시간대를 잘못 넣었으면 기본값(오전 9시~밤 11시 30분마다, 한국 시간)을 쓴다 */
    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        if (enabled()) {
            registrar.addTriggerTask(new TriggerTask(this::scheduled, new CronTrigger(cron(), CodeNotifier.zoneOf(notify.zone()))));
        }
    }

    String cron() {
        String cron = notify.cron() == null ? "" : notify.cron().strip();
        return CronExpression.isValidExpression(cron) ? cron : CodeNotifier.DEFAULT_CRON;
    }

    @EventListener(ApplicationReadyEvent.class)
    void logStatus() {
        if (enabled()) {
            log.info("discord schedule notifications on ({} {}, star rail endgame {}, blue archive pickups {}, raids {})", cron(),
                    CodeNotifier.zoneOf(notify.zone()), properties.endgameAlerts() ? "on" : "off", properties.pickupAlerts() ? "on" : "off",
                    properties.raidAlerts() ? "on" : "off");
        }
    }

    void scheduled() {
        try {
            check();
        } catch (RuntimeException e) {
            // 다음 확인 때 다시 한다. 예외 메시지에 주소가 들어 있을 수 있어서 종류만 남긴다
            log.warn("discord schedule notification failed: {}", e.getClass().getSimpleName());
        }
    }

    /** 받아 둔 일정을 보고 알릴 것을 알린다. 이번에 보낸 글 수를 돌려준다 */
    int check() {
        if (!enabled()) {
            return 0;
        }
        int sent = 0;
        if (properties.endgameAlerts()) {
            sent += announceEndgame(endgame.schedule());
        }
        FutureSchedule schedule = properties.pickupAlerts() || properties.raidAlerts() ? futures.schedule() : null;
        if (properties.pickupAlerts()) {
            sent += announcePickups(pickups(schedule));
        }
        if (properties.raidAlerts()) {
            sent += announceRaids(raids(schedule));
        }
        return sent;
    }

    private boolean quiet(Instant now, ZoneId zone) {
        return now.atZone(zone).getHour() < QUIET_UNTIL_HOUR;
    }

    /** 마지막 날(한국 시간)이 내일이나 오늘인지 */
    private static boolean endsSoon(Instant until, Instant now, ZoneId zone) {
        LocalDate tomorrow = now.atZone(zone).toLocalDate().plusDays(1);
        return until.isAfter(now) && !until.atZone(zone).toLocalDate().isAfter(tomorrow);
    }

    /**
     * 지금 열린 스타레일 고난이도 기수 중 곧 끝나는 것을 알린다
     *
     * @return 이번에 보낸 글 수
     */
    int announceEndgame(EndgameSchedule schedule) {
        if (!notify.enabled() || schedule == null || schedule.checkedAt() == null || !STAR_RAIL.equals(schedule.game())) {
            return 0;
        }
        Instant now = clock.instant();
        ZoneId zone = CodeNotifier.zoneOf(notify.zone());
        if (quiet(now, zone)) {
            return 0;
        }
        Set<String> seen = null;
        int sent = 0;
        for (EndgameSchedule.Season season : schedule.seasons()) {
            if (season == null || season.mode() == null || season.title() == null || season.startsAt() == null || season.endsAt() == null
                    || season.startsAt().isAfter(now) || !endsSoon(season.endsAt(), now, zone)) {
                continue;
            }
            if (seen == null) {
                seen = notified.seen(ENDGAME_SOURCE);
            }
            // 기수는 콘텐츠와 시작 시각으로 가린다 (끝나는 때는 공지가 고쳐지면 바뀔 수 있다)
            String key = season.mode() + "@" + season.startsAt().getEpochSecond();
            if (key.length() > MAX_KEY || seen.contains(key)) {
                continue;
            }
            if ((sent > 0 && !DiscordWebhook.pause(pause)) || !webhook.post(endgamePayload(season, zone))) {
                continue;
            }
            notified.add(ENDGAME_SOURCE, key, clock.instant());
            seen.add(key);
            sent++;
            log.info("discord endgame notification sent: {} season ending", season.mode());
        }
        return sent;
    }

    private Map<String, Object> endgamePayload(EndgameSchedule.Season season, ZoneId zone) {
        String title = cut(season.title());
        List<String> lines = new ArrayList<>();
        lines.add("**" + MINUTE.format(season.endsAt().atZone(zone)) + "까지**");
        lines.add(ARBITRATION.equals(season.mode()) ? "버전 업데이트 점검이 시작되면 다음 회차로 바뀌어요." : "그 뒤에는 다음 기수로 바뀌어요.");
        Map<String, Object> embed = new LinkedHashMap<>();
        embed.put("title", season.name() == null || season.name().isBlank() ? title : title + " · " + cut(season.name()));
        siteLink(STAR_RAIL, "checklist").ifPresent(url -> embed.put("url", url));
        embed.put("color", STAR_RAIL_COLOR);
        embed.put("description", String.join("\n", lines));
        return payload(STAR_RAIL, "붕괴: 스타레일 " + CodeNotifier.escape(title) + " 초기화가 다가왔어요", embed);
    }

    /**
     * 미래시에서 알릴 모집을 고른다: 한국 공지로 확정된 일정의 픽업 학생을 기간이 같은 것끼리 묶는다 (오늘 한눈에 화면과 같은 묶음)
     */
    static List<Pickup> pickups(FutureSchedule schedule) {
        if (schedule == null || schedule.checkedAt() == null) {
            return List.of();
        }
        List<Pickup> out = new ArrayList<>();
        for (FutureSchedule.Content content : schedule.contents()) {
            if (!content.confirmed() || content.id() == null || content.id().isBlank()) {
                continue;
            }
            Map<List<Instant>, List<Student>> windows = new LinkedHashMap<>();
            for (FutureSchedule.Recruitment recruitment : content.recruitments()) {
                if (!recruitment.pickup() || GIVEN.equals(recruitment.type()) || recruitment.student() == null
                        || recruitment.student().isBlank()) {
                    continue;
                }
                Instant since = recruitment.since() != null ? recruitment.since() : content.startAt();
                Instant until = recruitment.until() != null ? recruitment.until() : content.endAt();
                if (since == null) {
                    continue;
                }
                windows.computeIfAbsent(Arrays.asList(since, until), key -> new ArrayList<>())
                        .add(new Student(recruitment.student().strip(), label(recruitment)));
            }
            windows.forEach((window, students) -> out.add(new Pickup(pickupId(content.id(), window.get(0)), List.copyOf(students),
                    content.spoiler() ? null : content.name(), window.get(0), window.get(1))));
        }
        return out;
    }

    /**
     * 모집 한 묶음의 열쇠: "시작 시각:일정 번호의 해시". 몰루로그의 일정 번호는 길어서("natsuzora-no-yakusoku-rerun")
     * 그대로 쓰면 적어 두는 칸(40자)을 넘는다. String.hashCode는 값이 정해져 있어서 서버를 다시 켜도 같다
     */
    static String pickupId(String contentId, Instant since) {
        return since.getEpochSecond() + ":" + Integer.toHexString(contentId.hashCode());
    }

    /** 모집 종류 이름 (사이트 미래시 화면과 같은 말). 따로 적을 것이 없으면 null */
    private static String label(FutureSchedule.Recruitment recruitment) {
        String kind = recruitment.rerun() ? "복각" : "신규";
        return switch (recruitment.type() == null ? "" : recruitment.type()) {
            case "usual" -> kind;
            case "limited" -> "한정 " + kind;
            case "fes" -> "페스 " + kind;
            case "recollect" -> "리콜렉트";
            case "archive" -> "아카이브";
            case "encore" -> "앙코르";
            default -> recruitment.rerun() ? "복각" : null;
        };
    }

    /**
     * 막 열린 모집과 곧 끝나는 모집을 알린다
     *
     * @return 이번에 보낸 글 수
     */
    int announcePickups(List<Pickup> pickups) {
        if (!notify.enabled() || pickups == null || pickups.isEmpty()) {
            return 0;
        }
        Instant now = clock.instant();
        ZoneId zone = CodeNotifier.zoneOf(notify.zone());
        if (quiet(now, zone)) {
            return 0;
        }
        Set<String> seen = null;
        int sent = 0;
        for (Pickup pickup : pickups) {
            if (pickup == null || pickup.id() == null || pickup.id().length() + "#ending".length() > MAX_KEY || pickup.since() == null
                    || pickup.students() == null || pickup.students().isEmpty()) {
                continue;
            }
            // 아직 열리지 않았거나 이미 끝난 모집
            if (pickup.since().isAfter(now) || (pickup.until() != null && !pickup.until().isAfter(now))) {
                continue;
            }
            boolean started = now.isBefore(pickup.since().plus(START_WINDOW));
            boolean ending = pickup.until() != null && endsSoon(pickup.until(), now, zone);
            if (!started && !ending) {
                continue;
            }
            if (seen == null) {
                seen = notified.seen(PICKUP_SOURCE);
            }
            String startKey = pickup.id() + "#start";
            String endKey = pickup.id() + "#ending";
            Kind kind = started && !seen.contains(startKey) ? Kind.START : ending && !seen.contains(endKey) ? Kind.ENDING : null;
            if (kind == null) {
                continue;
            }
            if ((sent > 0 && !DiscordWebhook.pause(pause)) || !webhook.post(pickupPayload(pickup, kind, zone))) {
                continue;
            }
            Instant at = clock.instant();
            if (kind == Kind.START) {
                notified.add(PICKUP_SOURCE, startKey, at);
                seen.add(startKey);
            }
            // 열릴 때 알림에도 기한이 적혀 있어서, 이미 내일 안에 끝나는 모집이면 마감 알림을 겸한다
            if (kind == Kind.ENDING || ending) {
                notified.add(PICKUP_SOURCE, endKey, at);
                seen.add(endKey);
            }
            sent++;
            log.info("discord pickup notification sent: {} ({})", pickup.id(), kind == Kind.START ? "start" : "ending");
        }
        return sent;
    }

    private Map<String, Object> pickupPayload(Pickup pickup, Kind kind, ZoneId zone) {
        List<Student> shown = pickup.students().stream().limit(MAX_STUDENTS).toList();
        int more = pickup.students().size() - shown.size();
        String names = String.join(" · ", shown.stream().map(student -> CodeNotifier.escape(cut(student.name()))).toList())
                + (more > 0 ? " 외 " + more + "명" : "");
        List<String> lines = new ArrayList<>();
        for (Student student : shown) {
            lines.add("**" + CodeNotifier.escape(cut(student.name())) + "**" + (student.label() == null ? "" : " " + student.label()));
        }
        if (more > 0) {
            lines.add("외 " + more + "명");
        }
        String until = pickup.until() == null ? null : MINUTE.format(pickup.until().atZone(zone)) + "까지";
        if (kind == Kind.START) {
            lines.add(MINUTE.format(pickup.since().atZone(zone)) + "부터" + (until == null ? "" : " " + until));
            lines.add("점검이 있는 날은 점검이 끝난 뒤에 열려요.");
        } else if (until != null) {
            lines.add(until);
        }
        Map<String, Object> embed = new LinkedHashMap<>();
        String event = pickup.event() == null || pickup.event().isBlank() ? "학생 모집" : cut(pickup.event());
        embed.put("title", event + (kind == Kind.ENDING ? " 마감 임박" : ""));
        siteLink(BLUE_ARCHIVE, "futures").ifPresent(url -> embed.put("url", url));
        embed.put("color", BLUE_ARCHIVE_COLOR);
        embed.put("description", String.join("\n", lines));
        String content = (kind == Kind.START ? "블루 아카이브 새 모집이 열려요: " : "블루 아카이브 모집 마감이 다가왔어요: ") + names;
        return payload(BLUE_ARCHIVE, content, embed);
    }

    /** 미래시에서 알릴 총력전·대결전을 고른다: 한국 공지로 확정된 회차만 */
    static List<Raid> raids(FutureSchedule schedule) {
        if (schedule == null || schedule.checkedAt() == null) {
            return List.of();
        }
        List<Raid> out = new ArrayList<>();
        for (FutureSchedule.Content content : schedule.contents()) {
            String kind = FutureSchedule.raidLabel(content);
            if (kind == null || !content.confirmed() || content.id() == null || content.id().isBlank() || content.startAt() == null
                    || content.name() == null || content.name().isBlank()) {
                continue;
            }
            out.add(new Raid(pickupId(content.id(), content.startAt()), kind, content.name().strip(), content.startAt(), content.endAt()));
        }
        return out;
    }

    /**
     * 막 시작한 총력전·대결전과 곧 끝나는 것을 알린다 (모집과 같은 규칙)
     *
     * @return 이번에 보낸 글 수
     */
    int announceRaids(List<Raid> raids) {
        if (!notify.enabled() || raids == null || raids.isEmpty()) {
            return 0;
        }
        Instant now = clock.instant();
        ZoneId zone = CodeNotifier.zoneOf(notify.zone());
        if (quiet(now, zone)) {
            return 0;
        }
        Set<String> seen = null;
        int sent = 0;
        for (Raid raid : raids) {
            if (raid == null || raid.id() == null || raid.id().length() + "#ending".length() > MAX_KEY || raid.since() == null
                    || raid.kind() == null || raid.boss() == null) {
                continue;
            }
            // 아직 시작하지 않았거나 이미 끝난 회차
            if (raid.since().isAfter(now) || (raid.until() != null && !raid.until().isAfter(now))) {
                continue;
            }
            boolean started = now.isBefore(raid.since().plus(START_WINDOW));
            boolean ending = raid.until() != null && endsSoon(raid.until(), now, zone);
            if (!started && !ending) {
                continue;
            }
            if (seen == null) {
                seen = notified.seen(RAID_SOURCE);
            }
            String startKey = raid.id() + "#start";
            String endKey = raid.id() + "#ending";
            Kind kind = started && !seen.contains(startKey) ? Kind.START : ending && !seen.contains(endKey) ? Kind.ENDING : null;
            if (kind == null) {
                continue;
            }
            if ((sent > 0 && !DiscordWebhook.pause(pause)) || !webhook.post(raidPayload(raid, kind, zone))) {
                continue;
            }
            Instant at = clock.instant();
            if (kind == Kind.START) {
                notified.add(RAID_SOURCE, startKey, at);
                seen.add(startKey);
            }
            // 시작 알림에도 기한이 적혀 있어서, 이미 내일 안에 끝나는 회차면 마감 알림을 겸한다
            if (kind == Kind.ENDING || ending) {
                notified.add(RAID_SOURCE, endKey, at);
                seen.add(endKey);
            }
            sent++;
            log.info("discord raid notification sent: {} ({})", raid.id(), kind == Kind.START ? "start" : "ending");
        }
        return sent;
    }

    private Map<String, Object> raidPayload(Raid raid, Kind kind, ZoneId zone) {
        String boss = CodeNotifier.escape(cut(raid.boss()));
        String until = raid.until() == null ? null : MINUTE.format(raid.until().atZone(zone)) + "까지";
        String line = kind == Kind.START
                ? MINUTE.format(raid.since().atZone(zone)) + "부터" + (until == null ? "" : " " + until)
                : until;
        Map<String, Object> embed = new LinkedHashMap<>();
        embed.put("title", raid.kind() + " · " + cut(raid.boss()) + (kind == Kind.ENDING ? " 마감 임박" : ""));
        siteLink(BLUE_ARCHIVE, "futures").ifPresent(url -> embed.put("url", url));
        embed.put("color", BLUE_ARCHIVE_COLOR);
        embed.put("description", "**" + line + "**");
        String content = kind == Kind.START
                ? "블루 아카이브 " + raid.kind() + "이 시작됐어요: " + boss
                : "블루 아카이브 " + raid.kind() + " 마감이 다가왔어요: " + boss;
        return payload(BLUE_ARCHIVE, content, embed);
    }

    private Map<String, Object> payload(String game, String content, Map<String, Object> embed) {
        String role = roles.get(game);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("username", "워프럭");
        payload.put("content", role == null ? content : "<@&" + role + "> " + content);
        payload.put("embeds", List.of(embed));
        // 정해 둔 역할만 부른다. 바깥에서 받은 이름에 @everyone 같은 글자가 있어도 아무도 부르지 않는다
        payload.put("allowed_mentions", role == null
                ? Map.of("parse", List.of())
                : Map.of("parse", List.of(), "roles", List.of(role)));
        return payload;
    }

    /** 사이트의 그 게임 화면 주소 (사이트 주소를 넣었을 때만) */
    private Optional<String> siteLink(String game, String page) {
        String site = notify.siteUrl() == null ? "" : notify.siteUrl().strip();
        if (!site.matches("https?://[^\\s#]+")) {
            return Optional.empty();
        }
        return Optional.of(site.replaceAll("/+$", "") + "/#" + game + "/" + page);
    }

    private static String cut(String text) {
        String value = text == null ? "" : text.replaceAll("[\\r\\n]+", " ").strip();
        return value.length() > MAX_TEXT ? value.substring(0, MAX_TEXT) + "…" : value;
    }
}
