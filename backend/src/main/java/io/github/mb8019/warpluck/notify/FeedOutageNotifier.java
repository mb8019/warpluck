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

import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * 받아 두는 목록을 오래 받지 못할 때와 다시 받기 시작했을 때 디스코드로 알린다 (언제 보낼지는 FeedWatcher가 정한다).
 * 운영 알림이라 역할을 부르지 않는다. 따로 정한 웹후크(warpluck.notify.feeds.webhook-url)가 있으면 그쪽으로,
 * 없으면 리딤코드 알림과 같은 웹후크로 보낸다. 밤(0시~9시, 한국 시간)에는 보내지 않는다
 */
@Component
public class FeedOutageNotifier {

    static final int QUIET_UNTIL_HOUR = 9;
    static final int COLOR = 0xe2a56c;
    /** 한 글에 적는 목록 수 */
    static final int MAX_LINES = 25;
    private static final DateTimeFormatter MINUTE = DateTimeFormatter.ofPattern("M월 d일(E) a h:mm", Locale.KOREAN);

    /**
     * 못 받고 있는 목록 하나
     *
     * @param label 목록 이름 (예: 원신 리딤코드)
     * @param since 못 받는 것을 처음 본 때
     */
    public record Down(String label, Instant since) {
    }

    private final DiscordWebhook webhook;
    private final CodeNotifyProperties notify;
    private final FeedAlertProperties properties;
    private final boolean hasWebhook;

    public FeedOutageNotifier(RestClient notifyRestClient, CodeNotifyProperties notify, FeedAlertProperties properties) {
        String own = properties.ownWebhook();
        this.hasWebhook = own != null || notify.enabled();
        this.webhook = new DiscordWebhook(notifyRestClient, own != null ? own : notify.discordWebhookUrl());
        this.notify = notify;
        this.properties = properties;
    }

    /** 알림을 보낼 수 있는지 (켜 두었고 웹후크가 있다) */
    public boolean enabled() {
        return properties.enabled() && hasWebhook;
    }

    public Duration after() {
        return properties.after();
    }

    public Duration checkEvery() {
        return properties.checkEvery();
    }

    /** 밤이라 보내지 않는 때인지 */
    public boolean quiet(Instant now) {
        return now.atZone(zone()).getHour() < QUIET_UNTIL_HOUR;
    }

    private ZoneId zone() {
        return CodeNotifier.zoneOf(notify.zone());
    }

    /** 오래 못 받고 있는 목록을 한 글로 알린다. 디스코드가 받았으면 true */
    public boolean alert(List<Down> down, Instant now) {
        if (!enabled() || down == null || down.isEmpty()) {
            return false;
        }
        List<String> lines = new ArrayList<>();
        for (Down feed : down.stream().limit(MAX_LINES).toList()) {
            lines.add("**" + CodeNotifier.escape(feed.label()) + "** · " + MINUTE.format(feed.since().atZone(zone())) + "부터 (" + lasted(feed.since(), now) + ")");
        }
        if (down.size() > MAX_LINES) {
            lines.add("외 " + (down.size() - MAX_LINES) + "개");
        }
        lines.add("");
        lines.add("화면에는 예전에 받은 목록이 보이고, 새 소식 알림이 늦어질 수 있어요. 다시 받기 시작하면 알려 드려요.");
        Map<String, Object> embed = new LinkedHashMap<>();
        embed.put("title", "목록을 받지 못하고 있어요");
        embed.put("color", COLOR);
        embed.put("description", String.join("\n", lines));
        return webhook.post(payload("워프럭 서버가 받아 오지 못하는 목록이 있어요", List.of(embed)));
    }

    /** 알렸던 목록을 다시 받기 시작했다고 알린다. 디스코드가 받았으면 true */
    public boolean recovered(List<String> labels) {
        if (!enabled() || labels == null || labels.isEmpty()) {
            return false;
        }
        String names = String.join(" · ", labels.stream().limit(MAX_LINES).map(CodeNotifier::escape).toList())
                + (labels.size() > MAX_LINES ? " 외 " + (labels.size() - MAX_LINES) + "개" : "");
        return webhook.post(payload("다시 받기 시작했어요: " + names, List.of()));
    }

    /** "13시간째", "2일째" */
    static String lasted(Instant since, Instant now) {
        long hours = Math.max(0, Duration.between(since, now).toHours());
        return hours >= 48 ? (hours / 24) + "일째" : Math.max(1, hours) + "시간째";
    }

    private static Map<String, Object> payload(String content, List<Map<String, Object>> embeds) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("username", "워프럭");
        payload.put("content", content);
        if (!embeds.isEmpty()) {
            payload.put("embeds", embeds);
        }
        // 아무도 부르지 않는다
        payload.put("allowed_mentions", Map.of("parse", List.of()));
        return payload;
    }
}
