package io.github.mb8019.warpluck.notify;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import io.github.mb8019.warpluck.broadcast.Broadcast;

/**
 * 특별방송이 시작되면 리딤코드 알림과 같은 디스코드 웹후크로 그 게임 역할을 불러 한 번 알린다.
 * "@원신 원신 특별방송이 시작됐어요: 7.2 버전 특별 방송" + 보러 가는 주소.
 * <ul>
 * <li>방송마다 한 번만 보낸다 (DB에 기억해서 서버를 다시 켜도 또 보내지 않는다)
 * <li>시작하고 window 안에만 보낸다: 서버가 오래 꺼져 있다 켜졌을 때 끝난 방송을 알리지 않는다
 * <li>디스코드가 받지 못하면 알린 것으로 치지 않아서 다음 확인 때 다시 보낸다
 * </ul>
 */
@Component
public class BroadcastNotifier {

    private static final Logger log = LoggerFactory.getLogger(BroadcastNotifier.class);
    static final String SOURCE = "broadcast";
    private static final Map<String, String> NAMES = Map.of(
            "genshin", "원신",
            "starrail", "붕괴: 스타레일",
            "zzz", "젠레스 존 제로",
            "wuwa", "명조",
            "bluearchive", "블루 아카이브",
            "eternalreturn", "이터널 리턴",
            "maplestory", "메이플스토리",
            "silverpalace", "실버 팰리스",
            "lostark", "로스트아크");

    private final NotifiedNews notified;
    private final DiscordWebhook webhook;
    private final CodeNotifyProperties notify;
    private final Clock clock;
    private final Duration pause;
    private final Map<String, String> roles;

    @Autowired
    public BroadcastNotifier(NotifiedNews notified, RestClient notifyRestClient, CodeNotifyProperties notify) {
        this(notified, notifyRestClient, notify, Clock.systemUTC(), CodeNotifier.PAUSE);
    }

    BroadcastNotifier(NotifiedNews notified, RestClient restClient, CodeNotifyProperties notify, Clock clock, Duration pause) {
        this.notified = notified;
        this.webhook = new DiscordWebhook(restClient, notify.discordWebhookUrl());
        this.notify = notify;
        this.clock = clock;
        this.pause = pause;
        this.roles = CodeNotifier.roles(notify.discordRoles()).ids();
    }

    /**
     * 막 시작한 방송을 (아직 안 알렸으면) 알린다
     *
     * @param window 시작하고 이 시간 안에만 알린다
     * @return 이번에 보낸 수
     */
    public int announce(List<Broadcast> broadcasts, Duration window) {
        if (!notify.enabled() || broadcasts == null) {
            return 0;
        }
        Instant now = clock.instant();
        List<Broadcast> due = broadcasts.stream()
                .filter(b -> b.startsAt() != null && !now.isBefore(b.startsAt()) && now.isBefore(b.startsAt().plus(window)))
                .filter(b -> b.id() != null && b.id().length() <= 40 && NAMES.containsKey(b.game()))
                .toList();
        if (due.isEmpty()) {
            return 0;
        }
        Set<String> seen = notified.seen(SOURCE);
        int sent = 0;
        for (Broadcast broadcast : due) {
            if (seen.contains(broadcast.id())) {
                continue;
            }
            if (sent > 0 && !DiscordWebhook.pause(pause)) {
                break;
            }
            if (!webhook.post(payload(broadcast))) {
                continue;
            }
            notified.add(SOURCE, broadcast.id(), clock.instant());
            seen.add(broadcast.id());
            sent++;
            log.info("discord broadcast notification sent: {}", broadcast.id());
        }
        return sent;
    }

    /** "블루 아카이브 한섭", "원신" */
    static String name(Broadcast broadcast) {
        String name = NAMES.getOrDefault(broadcast.game(), broadcast.game());
        if ("kr".equals(broadcast.region())) {
            return name + " 한섭";
        }
        if ("jp".equals(broadcast.region())) {
            return name + " 일섭";
        }
        return name;
    }

    Map<String, Object> payload(Broadcast broadcast) {
        String role = roles.get(broadcast.game());
        StringBuilder content = new StringBuilder();
        if (role != null) {
            content.append("<@&").append(role).append("> ");
        }
        // 일섭은 페스·주년 방송만 알린다
        content.append(name(broadcast)).append("jp".equals(broadcast.region()) ? " 페스 방송이 시작됐어요" : " 특별방송이 시작됐어요");
        if (broadcast.title() != null && !broadcast.title().isBlank()) {
            content.append(": ").append(CodeNotifier.escape(broadcast.title().strip()));
        }
        String url = broadcast.watchUrl() != null ? broadcast.watchUrl() : broadcast.noticeUrl();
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
