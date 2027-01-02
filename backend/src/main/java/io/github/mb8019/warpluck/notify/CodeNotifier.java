package io.github.mb8019.warpluck.notify;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.Trigger;
import org.springframework.scheduling.config.TriggerTask;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.scheduling.support.CronTrigger;
import org.springframework.scheduling.support.SimpleTriggerContext;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import io.github.mb8019.warpluck.bluearchive.BlueArchiveCouponService;
import io.github.mb8019.warpluck.eternalreturn.EternalReturnCouponService;
import io.github.mb8019.warpluck.codes.RedeemCodeService;
import io.github.mb8019.warpluck.codes.RedeemCodes;
import io.github.mb8019.warpluck.game.Game;
import io.github.mb8019.warpluck.silverpalace.SilverPalaceCodeService;
import io.github.mb8019.warpluck.trickcal.TrickcalCouponService;

/**
 * 정한 때마다(기본 오전 9시부터 밤 11시까지 30분마다, 정각과 30분) 게임들(원신·스타레일·젠레스·명조·블루 아카이브·이터널 리턴·실버 팰리스)의 지금 쓸 수 있는 리딤코드·쿠폰을 확인해서 디스코드 웹후크로 알린다.
 * 실제 확인은 정한 때보다 DELAY(5분) 늦게(9:05, 9:35, …) 하고, 그때마다 목록을 새로 받는다: 블루 아카이브 쿠폰 공지는 정각에 올라오는데
 * 정각에 바로 확인하면 아직 목록에 보이지 않아 한 시간 늦게 알리게 된다.
 * 이터널 리턴 쿠폰은 그 사이에도 따로 더 자주(기본 10분마다, 같은 시간대) 확인한다: 카운트다운 쿠폰처럼 하루이틀만 쓸 수 있는 쿠폰이 있다.
 * <ul>
 * <li>새 코드: 알린 적 없는 코드를 나온 날 바로 알린다 (밤에 나온 코드는 아침 9시에)
 * <li>마감 알림: 알린 코드가 내일(이나 오늘) 끝나면 한 번 더 알린다. 하루 전 첫 확인(아침 9시)에 보낸다.
 * 새로 알릴 때 이미 내일 안에 끝나는 코드는 그 알림이 마감 알림을 겸한다
 * </ul>
 * 게임마다 메시지를 따로 보내고, 그 게임에 정해 둔 역할이 있으면 메시지 앞에서 부른다 (예: "@명조 명조 새 리딤코드가 나왔어요").
 * 보낼 것이 없으면 보내지 않는다. 보내지 못하면 알린 것으로 치지 않아서 다음 확인 때 다시 보낸다.
 * 웹후크 주소는 비밀값이라 로그에 남기지 않는다 (오류도 상태 코드만 남긴다).
 */
@Component
public class CodeNotifier implements SchedulingConfigurer {

    private static final Logger log = LoggerFactory.getLogger(CodeNotifier.class);
    /** 디스코드 한도: 메시지 하나에 embed 10개, embed 글 4096자, 메시지 전체 6000자. 여유를 두고 자른다 */
    static final int MAX_EMBEDS = 10;
    static final int MAX_DESCRIPTION = 3800;
    static final int MAX_MESSAGE = 5500;
    static final int MAX_REWARDS = 300;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("M월 d일", Locale.KOREAN);
    private static final DateTimeFormatter MINUTE = DateTimeFormatter.ofPattern("M월 d일 a h:mm", Locale.KOREAN);
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final String DEFAULT_CRON = "0 0/30 9-23 * * *";
    static final String DEFAULT_ETERNAL_RETURN_CRON = "0 0/10 9-23 * * *";
    /** 정한 때보다 이만큼 늦게 확인한다 (정각에 올라온 공지가 목록에 보이기까지 몇 초에서 몇 분 걸린다) */
    static final Duration DELAY = Duration.ofMinutes(5);
    /** 확인할 때 이보다 오래된 목록이면 새로 받는다 (화면이 몇 분 전에 받아 둔 목록을 그대로 쓰지 않게) */
    static final Duration FRESH = Duration.ofMinutes(1);
    /** 디스코드 웹후크 속도 제한(몇 초에 몇 번)에 걸리지 않게 메시지 사이를 띄우는 시간 */
    static final Duration PAUSE = Duration.ofSeconds(1);
    /** 역할 설정 한 칸: "wuwa=123…". 디스코드에서 복사한 역할 멘션 글(<@&123…>)을 그대로 넣어도 받는다 */
    private static final Pattern ROLE = Pattern.compile("([A-Za-z]+)\\s*[=:]\\s*(?:<@&)?(\\d{5,25})>?");

    /** 알림에 쓰는 게임 이름·색 (사이트 어두운 화면의 강조색) */
    private record Target(String slug, String name, String kind, int color) {

        String title() {
            return name + " " + kind;
        }

        /** "명조 새 리딤코드가 나왔어요", "블루 아카이브 새 쿠폰이 나왔어요" */
        String news() {
            return name + " 새 " + kind + subject() + " 나왔어요";
        }

        /** "명조 리딤코드가 곧 끝나요" */
        String ending() {
            return name + " " + kind + subject() + " 곧 끝나요";
        }

        private String subject() {
            return "쿠폰".equals(kind) ? "이" : "가";
        }
    }

    private static final Map<Game, Target> TARGETS = Map.of(
            Game.GENSHIN, new Target("genshin", "원신", "리딤코드", 0xf1c96b),
            Game.STAR_RAIL, new Target("starrail", "붕괴: 스타레일", "리딤코드", 0x9cc8f5),
            Game.ZZZ, new Target("zzz", "젠레스 존 제로", "리딤코드", 0xd6ef4f),
            Game.WUTHERING_WAVES, new Target("wuwa", "명조", "리딤코드", 0x6ad3c6));
    private static final Target BLUE_ARCHIVE = new Target("bluearchive", "블루 아카이브", "쿠폰", 0x49c5ff);
    private static final Target ETERNAL_RETURN = new Target("eternalreturn", "이터널 리턴", "쿠폰", 0x9b8cff);
    private static final Target SILVER_PALACE = new Target("silverpalace", "실버 팰리스", "리딤코드", 0xc9d2e8);
    private static final Target TRICKCAL = new Target("trickcal", "트릭컬", "쿠폰", 0x86d98a);
    /** 역할 설정에 쓰는 게임 이름 (limbus는 유튜브 영상 알림이 쓴다) */
    static final List<String> SLUGS = List.of("genshin", "starrail", "zzz", "wuwa", "bluearchive", "limbus", "eternalreturn", "silverpalace", "maplestory", "trickcal", "lostark");

    private final RedeemCodeService redeemCodes;
    private final BlueArchiveCouponService coupons;
    private final EternalReturnCouponService eternalReturn;
    private final SilverPalaceCodeService silverPalace;
    private final TrickcalCouponService trickcal;
    private final NotifiedCodes notified;
    private final DiscordWebhook webhook;
    private final CodeNotifyProperties properties;
    private final Clock clock;
    private final Duration pause;
    private final Roles roles;
    /** 모든 게임 확인과 이터널 리턴만 확인이 겹쳐도 같은 쿠폰을 두 번 알리지 않게 한 번에 하나씩 한다 */
    private final ReentrantLock lock = new ReentrantLock();

    @Autowired
    public CodeNotifier(RedeemCodeService redeemCodes, BlueArchiveCouponService coupons, EternalReturnCouponService eternalReturn,
            SilverPalaceCodeService silverPalace, TrickcalCouponService trickcal, NotifiedCodes notified, RestClient notifyRestClient, CodeNotifyProperties properties) {
        this(redeemCodes, coupons, eternalReturn, silverPalace, trickcal, notified, notifyRestClient, properties, Clock.systemUTC(), PAUSE);
    }

    CodeNotifier(RedeemCodeService redeemCodes, BlueArchiveCouponService coupons, EternalReturnCouponService eternalReturn,
            SilverPalaceCodeService silverPalace, TrickcalCouponService trickcal, NotifiedCodes notified, RestClient restClient, CodeNotifyProperties properties, Clock clock, Duration pause) {
        this.redeemCodes = redeemCodes;
        this.coupons = coupons;
        this.eternalReturn = eternalReturn;
        this.silverPalace = silverPalace;
        this.trickcal = trickcal;
        this.notified = notified;
        this.webhook = new DiscordWebhook(restClient, properties.discordWebhookUrl());
        this.properties = properties;
        this.clock = clock;
        this.pause = pause;
        this.roles = roles(properties.discordRoles());
    }

    /** 켜져 있는지 시작할 때 한 번 알린다 (설정을 넣은 사람이 확인할 수 있게. 주소는 남기지 않는다) */
    @EventListener(ApplicationReadyEvent.class)
    void announce() {
        if (properties.enabled()) {
            String eternalReturn = eternalReturnCron();
            log.info("discord code notifications on ({} {}, eternal return {}, roles for {})", cron(), zone(),
                    eternalReturn == null ? "with the others" : eternalReturn,
                    roles.ids().isEmpty() ? "no game" : String.join(", ", roles.ids().keySet().stream().sorted().toList()));
        } else if (properties.discordWebhookUrl() != null && !properties.discordWebhookUrl().isBlank()) {
            log.warn("discord code notifications off: the webhook setting is not an http(s) address");
        } else {
            // 웹후크를 넣지 않으면 리딤코드·쿠폰·림버스 영상·발푸밤·특별방송 알림이 모두 조용히 꺼진다. 설정이 빠진 것을 로그로 알 수 있게 한 줄 남긴다
            log.info("discord notifications off: WARPLUCK_DISCORD_WEBHOOK_URL is not set (no redeem code, coupon, limbus video, walpurgis or broadcast alerts)");
        }
        if (roles.ignored() > 0) {
            // 잘못 넣은 글 자체는 남기지 않는다 (웹후크 주소를 잘못 붙여 넣었을 수도 있다)
            log.warn("discord role setting: {} entries ignored (write game=role id separated by commas, games: {})",
                    roles.ignored(), String.join(", ", SLUGS));
        }
    }

    /**
     * 게임별 역할 번호와 알아듣지 못해 뺀 칸 수
     *
     * @param ids 게임(slug) → 디스코드 역할 번호
     */
    record Roles(Map<String, String> ids, int ignored) {
    }

    /** "wuwa=123…, bluearchive=<@&456…>" (쉼표·세미콜론·줄바꿈으로 나눔, 게임 이름은 대소문자 무시) */
    static Roles roles(String setting) {
        Map<String, String> ids = new HashMap<>();
        int ignored = 0;
        for (String entry : (setting == null ? "" : setting).split("[,;\\r\\n]+")) {
            if (entry.isBlank()) {
                continue;
            }
            Matcher matcher = ROLE.matcher(entry.strip());
            String slug = matcher.matches() ? matcher.group(1).toLowerCase(Locale.ROOT) : null;
            if (slug != null && SLUGS.contains(slug)) {
                ids.put(slug, matcher.group(2));
            } else {
                ignored++;
            }
        }
        return new Roles(Map.copyOf(ids), ignored);
    }

    /**
     * 웹후크를 넣었을 때만 확인을 건다. 시각·시간대를 잘못 넣어도 서버가 멈추지 않게, 그럴 때는 기본값(오전 9시~밤 11시 30분마다, 한국 시간)을 쓴다
     * (@Scheduled에 설정을 그대로 넣으면 잘못된 값 하나로 서버가 켜지지 않는다).
     * 이터널 리턴만 확인은 늦추지 않는다 (스팀 공지는 올라오면 바로 목록에 보인다)
     */
    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        if (properties.enabled()) {
            registrar.addTriggerTask(new TriggerTask(this::scheduled, delayed(new CronTrigger(cron(), zone()), DELAY)));
            String eternalReturn = eternalReturnCron();
            if (eternalReturn != null) {
                registrar.addTriggerTask(new TriggerTask(this::scheduledEternalReturn, new CronTrigger(eternalReturn, zone())));
            }
        }
    }

    /** cron이 정한 때마다 delay 늦게 (10:00, 10:30 → 10:05, 10:35). 켜진 직후에도 이번 시각을 건너뛰지 않게 시계를 delay만큼 당겨서 계산한다 */
    static Trigger delayed(Trigger cron, Duration delay) {
        return context -> {
            SimpleTriggerContext shifted = new SimpleTriggerContext(Clock.offset(context.getClock(), delay.negated()));
            shifted.update(minus(context.lastScheduledExecution(), delay), minus(context.lastActualExecution(), delay),
                    minus(context.lastCompletion(), delay));
            Instant next = cron.nextExecution(shifted);
            return next == null ? null : next.plus(delay);
        };
    }

    private static Instant minus(Instant instant, Duration delay) {
        return instant == null ? null : instant.minus(delay);
    }

    String cron() {
        String cron = properties.cron() == null ? "" : properties.cron().strip();
        if (CronExpression.isValidExpression(cron)) {
            return cron;
        }
        log.warn("discord code notifications: invalid time setting, using {}", DEFAULT_CRON);
        return DEFAULT_CRON;
    }

    /** 이터널 리턴만 따로 확인하는 때. 비웠으면 null (따로 확인하지 않는다), 잘못된 값이면 기본값 */
    String eternalReturnCron() {
        String cron = properties.eternalReturnCron() == null ? "" : properties.eternalReturnCron().strip();
        if (cron.isEmpty()) {
            return null;
        }
        if (CronExpression.isValidExpression(cron)) {
            return cron;
        }
        log.warn("discord eternal return coupon checks: invalid time setting, using {}", DEFAULT_ETERNAL_RETURN_CRON);
        return DEFAULT_ETERNAL_RETURN_CRON;
    }

    ZoneId zone() {
        return zoneOf(properties.zone());
    }

    /** 시간대 설정. 잘못된 값이면 한국 시간 */
    static ZoneId zoneOf(String setting) {
        try {
            return ZoneId.of(setting == null ? "" : setting.strip());
        } catch (java.time.DateTimeException e) {
            return KST;
        }
    }

    void scheduled() {
        run(true);
    }

    void scheduledEternalReturn() {
        run(false);
    }

    private void run(boolean all) {
        try {
            notifyCodes(all);
        } catch (RuntimeException e) {
            // 다음 확인 때 다시 한다. 예외 메시지에 주소가 들어 있을 수 있어서 종류만 남긴다
            log.warn("discord code notification failed: {}", e.getClass().getSimpleName());
        }
    }

    /** 새 코드와 곧 끝나는 코드를 알리고, 알린 코드 수를 돌려준다 (꺼져 있거나 보낼 것이 없으면 0) */
    int notifyCodes() {
        return notifyCodes(true);
    }

    /** 이터널 리턴 쿠폰만 확인해서 알린다 */
    int notifyEternalReturn() {
        return notifyCodes(false);
    }

    private int notifyCodes(boolean all) {
        if (!properties.enabled()) {
            return 0;
        }
        lock.lock();
        try {
            return send(all);
        } finally {
            lock.unlock();
        }
    }

    private int send(boolean all) {
        NotifiedCodes.Sent sent = notified.sent();
        Instant now = clock.instant();
        LocalDate tomorrow = now.atZone(KST).toLocalDate().plusDays(1);
        List<Section> fresh = new ArrayList<>();
        List<Section> ending = new ArrayList<>();
        if (all) {
            for (Game game : Game.values()) {
                Target target = TARGETS.get(game);
                if (target != null) {
                    sort(target, redeemCodes.codes(game, FRESH), sent, tomorrow, now, fresh, ending);
                }
            }
            sort(BLUE_ARCHIVE, coupons.codes(FRESH), sent, tomorrow, now, fresh, ending);
            sort(SILVER_PALACE, silverPalace.codes(FRESH), sent, tomorrow, now, fresh, ending);
            // 트릭컬은 게시물을 30분마다 따로 받아 둔다 (여기서는 받아 둔 것만 본다)
            sort(TRICKCAL, trickcal.codes(), sent, tomorrow, now, fresh, ending);
        }
        sort(ETERNAL_RETURN, eternalReturn.codes(FRESH), sent, tomorrow, now, fresh, ending);
        List<Message> messages = new ArrayList<>(messages(fresh, false));
        messages.addAll(messages(ending, true));
        int news = 0;
        int reminded = 0;
        for (int i = 0; i < messages.size(); i++) {
            if ((i > 0 && !DiscordWebhook.pause(pause)) || !webhook.post(payload(messages.get(i)))) {
                break;
            }
            Message message = messages.get(i);
            String slug = message.target().slug();
            List<RedeemCodes.Code> codes = message.embeds().stream().flatMap(embed -> embed.codes().stream()).toList();
            List<String> names = codes.stream().map(RedeemCodes.Code::code).toList();
            Instant at = clock.instant();
            if (message.ending()) {
                notified.remind(slug, names, at);
                reminded += codes.size();
            } else {
                notified.add(slug, names, at);
                // 이미 내일 안에 끝나는 새 코드는 이 알림(기한이 적혀 있다)으로 마감 알림을 대신한다
                notified.remind(slug, codes.stream().filter(code -> endsBy(code, precise(message.target()), tomorrow, now)).map(RedeemCodes.Code::code).toList(), at);
                news += codes.size();
            }
        }
        if (news + reminded > 0) {
            log.info("discord code notification sent: {} new codes, {} ending soon", news, reminded);
        }
        return news + reminded;
    }

    /** 한 게임에서 알릴 코드 */
    private record Section(Target target, List<RedeemCodes.Code> codes) {
    }

    /**
     * 한 게임의 목록을 새 코드와 마감 알림을 보낼 코드로 나눈다.
     * 목록을 받은 적이 없으면 건너뛴다 (다음에 받으면 그때 알린다)
     */
    private static void sort(Target target, RedeemCodes list, NotifiedCodes.Sent sent, LocalDate tomorrow, Instant now,
            List<Section> fresh, List<Section> ending) {
        if (list == null || list.checkedAt() == null) {
            return;
        }
        List<RedeemCodes.Code> news = new ArrayList<>();
        List<RedeemCodes.Code> soon = new ArrayList<>();
        for (RedeemCodes.Code code : list.codes()) {
            String key = NotifiedCodes.key(target.slug(), code.code());
            if (!sent.notified().contains(key)) {
                news.add(code);
            } else if (!sent.reminded().contains(key) && endsBy(code, precise(target), tomorrow, now)) {
                soon.add(code);
            }
        }
        if (!news.isEmpty()) {
            fresh.add(new Section(target, List.copyOf(news)));
        }
        if (!soon.isEmpty()) {
            ending.add(new Section(target, List.copyOf(soon)));
        }
    }

    /** 아직 쓸 수 있고, 마지막 날(사이트·알림에 보이는 날짜)이 내일이나 그 전인지 */
    static boolean endsBy(RedeemCodes.Code code, boolean precise, LocalDate tomorrow, Instant now) {
        return code.expiresAt() != null && now.isBefore(code.expiresAt()) && !lastDay(code.expiresAt(), precise).isAfter(tomorrow);
    }

    /** 마지막으로 쓸 수 있는 날 (expiry()가 보여 주는 날짜) */
    static LocalDate lastDay(Instant expiresAt, boolean precise) {
        Instant last = expiresAt.minusMillis(1);
        return dateOnly(expiresAt, precise) ? last.atOffset(ZoneOffset.UTC).toLocalDate() : last.atZone(KST).toLocalDate();
    }

    /**
     * 날짜만 아는 목록의 기한 (그날 끝을 UTC 0시로 받은 값). 블루 아카이브 쿠폰은 공지에서 늘 분까지 읽어서
     * UTC 0시(한국 시간 오전 9시)에 끝나도 날짜만 아는 값으로 보지 않는다 (사이트 쿠폰 화면과 같다)
     */
    private static boolean dateOnly(Instant expiresAt, boolean precise) {
        return !precise && expiresAt.atOffset(ZoneOffset.UTC).toLocalTime().equals(LocalTime.MIDNIGHT);
    }

    /** 기한을 늘 분까지 아는 목록인지 */
    private static boolean precise(Target target) {
        return BLUE_ARCHIVE.equals(target) || ETERNAL_RETURN.equals(target) || SILVER_PALACE.equals(target);
    }

    /**
     * 디스코드 메시지 하나: 한 게임의 코드. 코드가 많으면 그 게임을 embed 여러 개, 메시지 여러 개로 나눈다
     *
     * @param first  그 게임의 첫 메시지인지 (역할은 첫 메시지에서만 부른다)
     * @param ending 마감 알림인지 (아니면 새 코드 알림)
     */
    private record Message(Target target, List<Section> embeds, boolean first, boolean ending) {
    }

    /** 게임마다 메시지를 따로 만든다. 디스코드 한도를 넘지 않게 embed 글과 메시지를 나눈다 */
    private List<Message> messages(List<Section> sections, boolean ending) {
        List<Message> messages = new ArrayList<>();
        for (Section section : sections) {
            List<Section> pieces = new ArrayList<>();
            List<RedeemCodes.Code> part = new ArrayList<>();
            int length = 0;
            for (RedeemCodes.Code code : section.codes()) {
                int entry = entry(section.target(), code).length() + 2;
                if (!part.isEmpty() && length + entry > MAX_DESCRIPTION) {
                    pieces.add(new Section(section.target(), List.copyOf(part)));
                    part.clear();
                    length = 0;
                }
                part.add(code);
                length += entry;
            }
            pieces.add(new Section(section.target(), List.copyOf(part)));
            List<Section> current = new ArrayList<>();
            length = 0;
            boolean first = true;
            for (Section piece : pieces) {
                int size = description(piece).length() + piece.target().title().length();
                if (!current.isEmpty() && (current.size() == MAX_EMBEDS || length + size > MAX_MESSAGE)) {
                    messages.add(new Message(section.target(), current, first, ending));
                    current = new ArrayList<>();
                    length = 0;
                    first = false;
                }
                current.add(piece);
                length += size;
            }
            messages.add(new Message(section.target(), current, first, ending));
        }
        return messages;
    }

    private Map<String, Object> payload(Message message) {
        List<Map<String, Object>> embeds = new ArrayList<>();
        for (Section section : message.embeds()) {
            Map<String, Object> embed = new LinkedHashMap<>();
            embed.put("title", section.target().title() + (message.ending() ? " 마감 임박" : ""));
            siteLink(section.target()).ifPresent(url -> embed.put("url", url));
            embed.put("color", section.target().color());
            embed.put("description", description(section));
            embeds.add(embed);
        }
        String role = message.first() ? roles.ids().get(message.target().slug()) : null;
        String content = (message.ending() ? message.target().ending() : message.target().news())
                + " (" + DAY.format(clock.instant().atZone(KST))
                + (message.first() ? ")" : ", 이어서)");
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("username", "워프럭");
        payload.put("content", role == null ? content : "<@&" + role + "> " + content);
        payload.put("embeds", embeds);
        // 정해 둔 역할만 부른다. 보상 글에 @everyone 같은 글자가 있어도 아무도 부르지 않는다
        payload.put("allowed_mentions", role == null
                ? Map.of("parse", List.of())
                : Map.of("parse", List.of(), "roles", List.of(role)));
        return payload;
    }

    private Optional<String> siteLink(Target target) {
        String site = properties.siteUrl() == null ? "" : properties.siteUrl().strip();
        if (!site.matches("https?://[^\\s#]+")) {
            return Optional.empty();
        }
        return Optional.of(site.replaceAll("/+$", "") + "/#" + target.slug() + "/codes");
    }

    private static String description(Section section) {
        return String.join("\n\n", section.codes().stream().map(code -> entry(section.target(), code)).toList());
    }

    /** 코드 하나: 코드, 보상, 기한과 교환 방법 */
    static String entry(Target target, RedeemCodes.Code code) {
        StringBuilder out = new StringBuilder("**`").append(code.code()).append("`**");
        if (!code.rewards().isEmpty()) {
            String rewards = String.join(" · ", code.rewards());
            // 보상 글이 아주 길어도 한 코드가 embed 한도를 넘지 않게 자른다
            out.append('\n').append(escape(rewards.length() > MAX_REWARDS ? rewards.substring(0, MAX_REWARDS) + "…" : rewards));
        }
        List<String> tail = new ArrayList<>();
        if (code.expiresAt() != null) {
            tail.add(expiry(code.expiresAt(), precise(target)));
        }
        if ("bluearchive".equals(target.slug())) {
            if (code.redeemUrl() != null) {
                tail.add("[쿠폰 등록](" + code.redeemUrl() + ")");
            }
            if (code.noticeUrl() != null) {
                tail.add("[공지](" + code.noticeUrl() + ")");
            }
        } else if (SILVER_PALACE.equals(target)) {
            // 공식 사이트의 교환 코드 페이지 (로그인하고 코드를 직접 넣는다)와 코드를 알린 공지
            if (code.redeemUrl() != null) {
                tail.add("[교환 코드 페이지](" + code.redeemUrl() + ")");
            }
            if (code.noticeUrl() != null && code.noticeUrl().matches("https://[^\\s()]+")) {
                tail.add("[공지](" + code.noticeUrl() + ")");
            }
        } else if (TRICKCAL.equals(target)) {
            // 공식 쿠폰 입력 페이지와 코드를 알린 유튜브 게시물
            if (code.redeemUrl() != null) {
                tail.add("[쿠폰 입력](" + code.redeemUrl() + ")");
            }
            if (code.noticeUrl() != null) {
                tail.add("[공지](" + code.noticeUrl() + ")");
            }
        } else if (code.redeemUrl() != null) {
            tail.add("[교환하기](" + code.redeemUrl() + ")");
        } else {
            tail.add("게임 안에서 입력");
            // 이터널 리턴: 쿠폰을 알린 공식 공지
            if (code.noticeUrl() != null && code.noticeUrl().matches("https://[^\\s()]+")) {
                tail.add("[공지](" + code.noticeUrl() + ")");
            }
        }
        out.append('\n').append(String.join(" · ", tail));
        return out.toString();
    }

    /**
     * "11월 9일 오후 11:59까지" (한국 시간). 날짜만 아는 목록(그날 끝 UTC 0시로 받은 값)은 "10월 13일까지"로,
     * 사이트 화면과 같은 날짜가 되게 1ms 앞을 쓴다
     */
    static String expiry(Instant expiresAt, boolean precise) {
        if (dateOnly(expiresAt, precise)) {
            return DAY.format(lastDay(expiresAt, precise)) + "까지";
        }
        return MINUTE.format(expiresAt.minusMillis(1).atZone(KST)) + "까지";
    }

    /** 디스코드 글 꾸밈 기호를 그대로 보이게 한다 (보상 이름은 바깥 목록에서 온 글이다) */
    static String escape(String text) {
        return text.replaceAll("[\\r\\n]+", " ").replaceAll("([\\\\*_~`|>\\[\\]()#])", "\\\\$1");
    }
}
