package io.github.mb8019.warpluck.notify;

import java.time.Clock;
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
            // 마지막 날(한국 시간)이 내일이나 오늘
            boolean endingSoon = !reward.until().atZone(zone).toLocalDate().isAfter(now.atZone(zone).toLocalDate().plusDays(1));
            if (!seen.contains(reward.id())) {
                if (!webhook.post(payload(reward, false, now, zone))) {
                    continue;
                }
                notified.add(SOURCE, reward.id(), clock.instant());
                if (endingSoon) {
                    notified.add(SOURCE, ending, clock.instant());
                }
                sent++;
                log.info("discord limbus reward notification sent: {}", reward.id());
            } else if (endingSoon && !seen.contains(ending)) {
                if (!webhook.post(payload(reward, true, now, zone))) {
                    continue;
                }
                notified.add(SOURCE, ending, clock.instant());
                sent++;
                log.info("discord limbus reward ending notification sent: {}", reward.id());
            }
        }
        return sent;
    }

    private Map<String, Object> payload(Alert reward, boolean ending, Instant now, ZoneId zone) {
        String content = VideoNotifier.NAME + (ending ? " 우편 보상 마감이 다가왔어요" : " 우편 보상이 있어요");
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
