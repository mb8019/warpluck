package io.github.mb8019.warpluck.notify;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * 림버스 컴퍼니 게임 내 보상(점검·사과 보상 광기, 접속하면 주는 기념 보상 등)을 리딤코드 알림과 같은 디스코드 웹후크로 알린다.
 * "@림버스 림버스 컴퍼니 우편 보상이 있어요" + 보상·기한·대상 + 스팀 공지 링크.
 * <ul>
 * <li>보상마다 한 번 알린다. 처음 켤 때도 아직 받을 수 있는 보상은 알린다 (기한이 지난 것은 알리지 않는다)
 * <li>받기 시작 알림: 공지가 미리 올라와 받을 수 있게 되는 때(from)가 첫 알림보다 OPEN_GAP 넘게 뒤면, 그때가 되면 한 번 더 알린다
 * ("오늘부터 받을 수 있어요"). 시작하고 OPEN_WINDOW 안에만 보낸다 (늦게 켠 서버가 지난 보상을 다시 부르지 않게)
 * <li>마감 알림: 알린 보상의 기한이 내일(이나 오늘)이면 한 번 더 알린다. 하루 전 첫 확인(아침 9시)에 보낸다.
 * 처음 알릴 때 이미 기한이 내일 안이면 그 알림이 겸한다
 * <li>밤(0시~9시, 한국 시간)에는 보내지 않고 아침 9시가 지나 처음 확인할 때 보낸다
 * <li>디스코드가 받지 못하면 알린 것으로 치지 않아서 다음 확인 때 다시 보낸다
 * </ul>
 */
@Component
public class LimbusRewardNotifier {

    private static final Logger log = LoggerFactory.getLogger(LimbusRewardNotifier.class);
    static final String SOURCE = "limbus-reward";
    static final int QUIET_UNTIL_HOUR = 9;
    static final int COLOR = 0xf39a3d;
    private static final DateTimeFormatter MINUTE = DateTimeFormatter.ofPattern("M월 d일(E) a h:mm", Locale.KOREAN);
    /** 시작 시각이 공지에 없던 날짜 ("11월 19일(목) 정기 업데이트 이후" → 그날 0시로 읽음) */
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("M월 d일(E)", Locale.KOREAN);
    private static final int MAX_TEXT = 200;
    /** 첫 알림과 받기 시작이 이만큼 안에 있으면 첫 알림("…부터")이 받기 시작 알림을 겸한다 */
    static final Duration OPEN_GAP = Duration.ofHours(6);
    /** 받기 시작 알림은 시작하고 이만큼 안에만 보낸다 */
    static final Duration OPEN_WINDOW = Duration.ofDays(1);

    /** 보내는 글: 새 보상, 받기 시작, 마감 임박 */
    private enum Kind { NEW, OPEN, ENDING }

    /**
     * 알릴 보상 하나
     *
     * @param id     공지 번호#순서 (한 번만 알리는 데 쓴다)
     * @param name   보상 이름 (없으면 null)
     * @param items  보상 ("광기 ×1,300")
     * @param target 지급 대상 (없으면 null)
     * @param from   받을 수 있게 되는 때 (없으면 null)
     * @param until  우편으로 받을 수 있는 마지막 때
     * @param notice 공지 제목
     * @param url    스팀 공지
     */
    public record Alert(String id, String name, String items, String target, Instant from, Instant until, String notice, String url) {
    }

    private final NotifiedNews notified;
    private final DiscordWebhook webhook;
    private final CodeNotifyProperties notify;
    private final Clock clock;
    private final String role;

    @Autowired
    public LimbusRewardNotifier(NotifiedNews notified, RestClient notifyRestClient, CodeNotifyProperties notify) {
        this(notified, notifyRestClient, notify, Clock.systemUTC());
    }

    LimbusRewardNotifier(NotifiedNews notified, RestClient restClient, CodeNotifyProperties notify, Clock clock) {
        this.notified = notified;
        this.webhook = new DiscordWebhook(restClient, notify.discordWebhookUrl());
        this.notify = notify;
        this.clock = clock;
        this.role = CodeNotifier.roles(notify.discordRoles()).ids().get(VideoNotifier.SLUG);
    }

    /**
     * 받을 수 있는 보상 중 아직 알리지 않은 것(과 마감이 다가온 것)을 알린다
     *
     * @return 이번에 보낸 글 수
     */
    public int announce(List<Alert> rewards) {
        if (!notify.enabled() || rewards == null || rewards.isEmpty()) {
            return 0;
        }
        Instant now = clock.instant();
        ZoneId zone = CodeNotifier.zoneOf(notify.zone());
        if (now.atZone(zone).getHour() < QUIET_UNTIL_HOUR) {
            return 0;
        }
        Set<String> seen = notified.seen(SOURCE);
        int sent = 0;
        for (Alert reward : rewards) {
            if (reward == null || reward.id() == null || reward.until() == null || !reward.until().isAfter(now)) {
                continue;
            }
            String ending = reward.id() + "#ending";
            String open = reward.id() + "#open";
            // 마지막 날(한국 시간)이 내일이나 오늘
            boolean endingSoon = !reward.until().atZone(zone).toLocalDate().isAfter(now.atZone(zone).toLocalDate().plusDays(1));
            boolean opened = reward.from() != null && !reward.from().isAfter(now) && now.isBefore(reward.from().plus(OPEN_WINDOW));
            if (!seen.contains(reward.id())) {
                if (!webhook.post(payload(reward, Kind.NEW, now, zone))) {
                    continue;
                }
                notified.add(SOURCE, reward.id(), clock.instant());
                // 이미 받을 수 있거나 곧(OPEN_GAP 안에) 받을 수 있으면 이 알림이 받기 시작 알림을 겸한다
                if (reward.from() != null && !reward.from().isAfter(now.plus(OPEN_GAP))) {
                    notified.add(SOURCE, open, clock.instant());
                }
                if (endingSoon) {
                    notified.add(SOURCE, ending, clock.instant());
                }
                sent++;
                log.info("discord limbus reward notification sent: {}", reward.id());
            } else if (opened && !seen.contains(open)) {
                if (!webhook.post(payload(reward, Kind.OPEN, now, zone))) {
                    continue;
                }
                notified.add(SOURCE, open, clock.instant());
                // 기한이 적혀 있어서 마감이 내일 안이면 마감 알림을 겸한다
                if (endingSoon) {
                    notified.add(SOURCE, ending, clock.instant());
                }
                sent++;
                log.info("discord limbus reward open notification sent: {}", reward.id());
            } else if (endingSoon && !seen.contains(ending)) {
                if (!webhook.post(payload(reward, Kind.ENDING, now, zone))) {
                    continue;
                }
                notified.add(SOURCE, ending, clock.instant());
                sent++;
                log.info("discord limbus reward ending notification sent: {}", reward.id());
            }
        }
        return sent;
    }

    private Map<String, Object> payload(Alert reward, Kind kind, Instant now, ZoneId zone) {
        boolean ending = kind == Kind.ENDING;
        String content = VideoNotifier.NAME + switch (kind) {
            case NEW -> " 우편 보상이 있어요";
            // 시각 없이 날짜만 적힌 시작("11월 19일 정기 업데이트 이후")은 "오늘부터"
            case OPEN -> reward.from().atZone(zone).toLocalTime().equals(LocalTime.MIDNIGHT)
                    ? " 우편 보상을 오늘부터 받을 수 있어요" : " 우편 보상을 지금 받을 수 있어요";
            case ENDING -> " 우편 보상 마감이 다가왔어요";
        };
        List<String> lines = new ArrayList<>();
        lines.add("**" + CodeNotifier.escape(cut(reward.items())) + "**");
        // 우편으로 주는 보상도, 접속하면 바로 주는 보상도 있어서 받는 곳은 적지 않는다
        String when = MINUTE.format(reward.until().atZone(zone)) + "까지 게임에서 받기";
        if (reward.from() != null && reward.from().isAfter(now)) {
            var from = reward.from().atZone(zone);
            when += " (" + (from.toLocalTime().equals(LocalTime.MIDNIGHT) ? DAY : MINUTE).format(from) + "부터)";
        }
        lines.add(when);
        if (reward.target() != null && !reward.target().isBlank()) {
            lines.add("대상: " + CodeNotifier.escape(cut(reward.target())));
        }
        Map<String, Object> embed = new LinkedHashMap<>();
        String title = reward.name() != null && !reward.name().isBlank() ? reward.name() : reward.notice();
        embed.put("title", cut(title == null || title.isBlank() ? "우편 보상" : title) + (ending ? " 마감 임박" : ""));
        if (reward.url() != null && reward.url().matches("https://store\\.steampowered\\.com/[^\\s]+")) {
            embed.put("url", reward.url());
        }
        embed.put("color", COLOR);
        embed.put("description", String.join("\n", lines));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("username", "워프럭");
        payload.put("content", role == null ? content : "<@&" + role + "> " + content);
        payload.put("embeds", List.of(embed));
        // 정해 둔 역할만 부른다. 공지 글에 @everyone 같은 글자가 있어도 아무도 부르지 않는다
        payload.put("allowed_mentions", role == null
                ? Map.of("parse", List.of())
                : Map.of("parse", List.of(), "roles", List.of(role)));
        return payload;
    }

    private static String cut(String text) {
        String value = text == null ? "" : text.replaceAll("[\\r\\n]+", " ").strip();
        return value.length() > MAX_TEXT ? value.substring(0, MAX_TEXT) + "…" : value;
    }
}
