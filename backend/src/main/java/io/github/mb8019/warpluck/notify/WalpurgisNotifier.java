package io.github.mb8019.warpluck.notify;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * 새 발푸르기스의 밤(림버스 컴퍼니) 공지를 리딤코드 알림과 같은 디스코드 웹후크로 한 번 알린다.
 * "@림버스 림버스 컴퍼니 제10회 발푸르기스의 밤 공지가 올라왔어요 (1월 8일(목) 시작)" + 스팀 공지 링크.
 * <ul>
 * <li>회차마다 한 번만 보낸다. 처음 켤 때 이미 공지된 회차와 공지된 지 2주가 지난 회차는 알리지 않고 기억만 한다
 * <li>밤(0시~9시, 한국 시간)에는 보내지 않고 아침 9시가 지나 처음 확인할 때 보낸다
 * <li>디스코드가 받지 못하면 알린 것으로 치지 않아서 다음 확인 때 다시 보낸다
 * </ul>
 */
@Component
public class WalpurgisNotifier {

    private static final Logger log = LoggerFactory.getLogger(WalpurgisNotifier.class);
    static final String SOURCE = "limbus-walpurgis";
    static final Duration RECENT = Duration.ofDays(14);
    static final int QUIET_UNTIL_HOUR = 9;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("M월 d일(E)", Locale.KOREAN);

    private final NotifiedNews notified;
    private final DiscordWebhook webhook;
    private final CodeNotifyProperties notify;
    private final Clock clock;
    private final String role;

    @Autowired
    public WalpurgisNotifier(NotifiedNews notified, RestClient notifyRestClient, CodeNotifyProperties notify) {
        this(notified, notifyRestClient, notify, Clock.systemUTC());
    }

    WalpurgisNotifier(NotifiedNews notified, RestClient restClient, CodeNotifyProperties notify, Clock clock) {
        this.notified = notified;
        this.webhook = new DiscordWebhook(restClient, notify.discordWebhookUrl());
        this.notify = notify;
        this.clock = clock;
        this.role = CodeNotifier.roles(notify.discordRoles()).ids().get(VideoNotifier.SLUG);
    }

    /**
     * 발푸르기스의 밤 한 회차를 (처음이면) 알린다
     *
     * @param start       시작일 (모르면 null)
     * @param announcedAt 처음 공지된 때 (모르면 null: 오래된 것으로 보지 않는다)
     * @param url         공지 링크 (기간·픽업은 공지 이미지에 있다)
     * @param names       시작일에 나오는 신규 인격·E.G.O
     * @return 이번에 보냈는지
     */
    public boolean announce(int number, LocalDate start, Instant announcedAt, String url, List<String> names) {
        if (!notify.enabled()) {
            return false;
        }
        String key = "walpurgis-" + number;
        Instant now = clock.instant();
        var seen = notified.seen(SOURCE);
        if (seen.isEmpty()) {
            // 처음 켤 때: 지금 공지된 회차는 알리지 않고 기억만 한다
            notified.add(SOURCE, key, now);
            log.info("discord walpurgis notifications: remembered the {}th walpurgis night", number);
            return false;
        }
        if (seen.contains(key)) {
            return false;
        }
        if (announcedAt != null && announcedAt.isBefore(now.minus(RECENT))) {
            notified.add(SOURCE, key, now);
            return false;
        }
        if (now.atZone(CodeNotifier.zoneOf(notify.zone())).getHour() < QUIET_UNTIL_HOUR) {
            return false;
        }
        if (!webhook.post(payload(number, start, url, names))) {
            return false;
        }
        notified.add(SOURCE, key, clock.instant());
        log.info("discord walpurgis notification sent: the {}th walpurgis night", number);
        return true;
    }

    private Map<String, Object> payload(int number, LocalDate start, String url, List<String> names) {
        StringBuilder content = new StringBuilder();
        if (role != null) {
            content.append("<@&").append(role).append("> ");
        }
        content.append(VideoNotifier.NAME).append(" 제").append(number).append("회 발푸르기스의 밤 공지가 올라왔어요");
        if (start != null) {
            content.append(" (").append(DAY.format(start)).append(" 시작)");
        }
        if (names != null && !names.isEmpty()) {
            content.append("\n신규: ").append(CodeNotifier.escape(String.join(" · ", names)));
        }
        if (url != null && url.matches("https://[^\\s]+")) {
            content.append('\n').append(url);
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("username", "워프럭");
        payload.put("content", content.toString());
        payload.put("allowed_mentions", role == null
                ? Map.of("parse", List.of())
                : Map.of("parse", List.of(), "roles", List.of(role)));
        return payload;
    }
}
