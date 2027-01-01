package io.github.mb8019.warpluck.notify;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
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
 * 실버 팰리스 공식 유튜브 게시물의 보상 소식을 리딤코드 알림과 같은 디스코드 웹후크로 알린다.
 * <ul>
 * <li>글마다 한 번 알린다. 올라온 지 MAX_AGE가 지난 글은 기억만 한다 (처음 켤 때 지난 글을 몰아 보내지 않게)
 * <li>기한이 적힌 보상은 마감이 내일(이나 오늘)이면 한 번 더 알린다. 처음 알릴 때 이미 그러면 그 알림이 겸한다
 * <li>밤(0시~9시, 한국 시간)에는 보내지 않고 아침 9시가 지나 처음 확인할 때 보낸다
 * <li>디스코드가 받지 못하면 알린 것으로 치지 않아서 다음 확인 때 다시 보낸다
 * </ul>
 */
@Component
public class SilverPalaceRewardNotifier {

    private static final Logger log = LoggerFactory.getLogger(SilverPalaceRewardNotifier.class);
    static final String SOURCE = "silverpalace-reward";
    /** 마감 알림을 보낸 글. 번호 뒤에 글을 덧붙이지 않고 출처를 따로 둔다 (번호가 36자라 적어 두는 칸 40자를 넘는다) */
    static final String ENDING_SOURCE = "silverpalace-reward-ending";
    static final int QUIET_UNTIL_HOUR = 9;
    static final int COLOR = 0xc9d2e8;
    /** 유튜브가 "3 days ago"처럼 날 수로만 알려 줘서 넉넉히 둔다 */
    static final Duration MAX_AGE = Duration.ofDays(3);
    private static final DateTimeFormatter MINUTE = DateTimeFormatter.ofPattern("M월 d일(E) a h:mm", Locale.KOREAN);

    /**
     * 알릴 글 하나
     *
     * @param id       유튜브 게시물 번호 (한 번만 알리는 데 쓴다)
     * @param kind     mail, event, code, giveaway
     * @param title    글의 첫 줄 (영어)
     * @param items    보상
     * @param codes    글에 적힌 리딤코드
     * @param postedAt 올라온 때 (어림, 모르면 null)
     * @param from     받을 수 있게 되는 때 (없으면 null)
     * @param until    받을 수 있는 마지막 때 (없으면 null)
     * @param url      유튜브 게시물
     */
    public record Alert(String id, String kind, String title, List<String> items, List<String> codes, Instant postedAt, Instant from, Instant until,
            String url) {
    }

    private final NotifiedNews notified;
    private final DiscordWebhook webhook;
    private final CodeNotifyProperties notify;
    private final Clock clock;
    private final Duration pause;
    private final String role;

    @Autowired
    public SilverPalaceRewardNotifier(NotifiedNews notified, RestClient notifyRestClient, CodeNotifyProperties notify) {
        this(notified, notifyRestClient, notify, Clock.systemUTC(), CodeNotifier.PAUSE);
    }

    SilverPalaceRewardNotifier(NotifiedNews notified, RestClient restClient, CodeNotifyProperties notify, Clock clock, Duration pause) {
        this.notified = notified;
        this.webhook = new DiscordWebhook(restClient, notify.discordWebhookUrl());
        this.notify = notify;
        this.clock = clock;
        this.pause = pause;
        this.role = CodeNotifier.roles(notify.discordRoles()).ids().get("silverpalace");
    }

    /**
     * 아직 알리지 않은 보상 글(과 마감이 다가온 것)을 알린다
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
        Set<String> ended = notified.seen(ENDING_SOURCE);
        int sent = 0;
        // 먼저 올라온 글부터 보낸다 (목록은 새 글부터다)
        for (Alert reward : rewards.reversed()) {
            boolean endingSoon = reward.until() != null && !reward.until().atZone(zone).toLocalDate().isAfter(now.atZone(zone).toLocalDate().plusDays(1));
            boolean fresh = !seen.contains(reward.id());
            if (fresh && (reward.postedAt() == null || reward.postedAt().isBefore(now.minus(MAX_AGE)))) {
                notified.add(SOURCE, reward.id(), now);
                fresh = false;
            }
            if (!fresh && !(endingSoon && !ended.contains(reward.id()))) {
                continue;
            }
            if (sent > 0 && !DiscordWebhook.pause(pause) || !webhook.post(payload(reward, fresh, now, zone))) {
                break;
            }
            if (fresh) {
                notified.add(SOURCE, reward.id(), clock.instant());
            }
            if (endingSoon) {
                notified.add(ENDING_SOURCE, reward.id(), clock.instant());
            }
            sent++;
            log.info("discord silver palace reward notification sent: {}{}", reward.id(), fresh ? "" : " (ending)");
        }
        return sent;
    }

    private Map<String, Object> payload(Alert reward, boolean fresh, Instant now, ZoneId zone) {
        String what = switch (reward.kind()) {
            case "code" -> "리딤코드";
            case "event" -> "이벤트 보상";
            case "giveaway" -> "추첨 이벤트";
            default -> "우편 보상";
        };
        String content = "실버 팰리스 " + what + (fresh ? " 소식이 올라왔어요" : " 마감이 다가왔어요");
        List<String> lines = new ArrayList<>();
        if (!reward.codes().isEmpty()) {
            lines.add("코드 **" + String.join("**, **", reward.codes()) + "**");
        }
        if (!reward.items().isEmpty()) {
            lines.add("**" + CodeNotifier.escape(String.join(" · ", reward.items())) + "**");
        }
        if (reward.from() != null && reward.from().isAfter(now)) {
            lines.add(MINUTE.format(reward.from().atZone(zone)) + "부터");
        }
        lines.add(reward.until() == null ? "기한은 글에 적혀 있지 않아요" : MINUTE.format(reward.until().atZone(zone)) + "까지");
        Map<String, Object> embed = new LinkedHashMap<>();
        embed.put("title", CharacterReveals.cut(reward.title(), 200));
        if (reward.url() != null && reward.url().matches("https://www\\.youtube\\.com/post/[A-Za-z0-9_-]+")) {
            embed.put("url", reward.url());
        }
        embed.put("color", COLOR);
        embed.put("description", String.join("\n", lines));
        embed.put("footer", Map.of("text", "실버 팰리스 공식 유튜브 게시물 (영어)"));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("username", "워프럭");
        payload.put("content", role == null ? content : "<@&" + role + "> " + content);
        payload.put("embeds", List.of(embed));
        // 정해 둔 역할만 부른다. 글에 @everyone 같은 글자가 있어도 아무도 부르지 않는다
        payload.put("allowed_mentions", role == null
                ? Map.of("parse", List.of())
                : Map.of("parse", List.of(), "roles", List.of(role)));
        return payload;
    }
}
