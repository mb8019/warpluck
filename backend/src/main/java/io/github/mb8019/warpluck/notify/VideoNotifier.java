package io.github.mb8019.warpluck.notify;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.CronTask;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.scheduling.support.CronTrigger;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * 정한 때마다(기본 오전 9시부터 밤 11시까지 10분마다) 림버스 컴퍼니 공식 유튜브(프로젝트문 채널)의 새 영상을 확인해서
 * 리딤코드 알림과 같은 디스코드 웹후크로 알린다 ("@림버스 림버스 컴퍼니 새 영상이 올라왔어요: 제목" + 영상 링크. 디스코드가 링크를 영상으로 보여 준다).
 * <ul>
 * <li>제목에 Limbus·림버스가 들어간 영상만 알린다 (채널에 다른 게임 영상이 올라와도 알리지 않는다)
 * <li>같은 영상을 일반 영상과 쇼츠로 같이 올리면 일반 영상 하나만 알린다
 * <li>처음 켤 때 이미 올라와 있던 영상은 알리지 않고 기억만 한다. 올라온 지 maxAge(기본 3일)가 지난 영상도 알리지 않는다
 * <li>목록을 받지 못하거나 디스코드가 받지 못하면 알린 것으로 치지 않아서 다음 확인 때 다시 한다
 * </ul>
 */
@Component
public class VideoNotifier implements SchedulingConfigurer {

    private static final Logger log = LoggerFactory.getLogger(VideoNotifier.class);
    static final String DEFAULT_CRON = "0 */10 9-23 * * *";
    /** 역할 설정(discord-roles)에서 부르는 이름 */
    static final String SLUG = "limbus";
    static final String NAME = "림버스 컴퍼니";
    private static final Pattern CHANNEL_ID = Pattern.compile("UC[A-Za-z0-9_-]{22}");

    private final YoutubeFeed feed;
    private final NotifiedVideos notified;
    private final DiscordWebhook webhook;
    private final CodeNotifyProperties notify;
    private final YoutubeNotifyProperties properties;
    private final Clock clock;
    private final Duration pause;
    private final String role;
    private final List<String> keywords;
    /** 목록을 받지 못하는 중인지 (받지 못할 때마다 경고를 남기지 않고 처음 한 번만 남긴다) */
    private volatile boolean failing;

    @Autowired
    public VideoNotifier(YoutubeFeed feed, NotifiedVideos notified, RestClient notifyRestClient, CodeNotifyProperties notify,
            YoutubeNotifyProperties properties) {
        this(feed, notified, notifyRestClient, notify, properties, Clock.systemUTC(), CodeNotifier.PAUSE);
    }

    VideoNotifier(YoutubeFeed feed, NotifiedVideos notified, RestClient restClient, CodeNotifyProperties notify,
            YoutubeNotifyProperties properties, Clock clock, Duration pause) {
        this.feed = feed;
        this.notified = notified;
        this.webhook = new DiscordWebhook(restClient, notify.discordWebhookUrl());
        this.notify = notify;
        this.properties = properties;
        this.clock = clock;
        this.pause = pause;
        this.role = CodeNotifier.roles(notify.discordRoles()).ids().get(SLUG);
        this.keywords = keywords(properties.keywords());
    }

    boolean enabled() {
        return notify.enabled() && properties.enabled() && channel() != null;
    }

    private String channel() {
        String id = properties.channelId() == null ? "" : properties.channelId().strip();
        return CHANNEL_ID.matcher(id).matches() ? id : null;
    }

    @EventListener(ApplicationReadyEvent.class)
    void announce() {
        if (enabled()) {
            log.info("discord youtube notifications on ({} {}, {} role {}, {})", cron(), zone(), SLUG, role == null ? "not set" : "set",
                    feed.usesApi() ? "youtube api" : "rss feed, no youtube api key");
        } else if (notify.enabled() && properties.enabled()) {
            log.warn("discord youtube notifications off: the channel id is not a youtube channel id");
        }
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        if (enabled()) {
            registrar.addCronTask(new CronTask(this::scheduled, new CronTrigger(cron(), zone())));
        }
    }

    String cron() {
        String cron = properties.cron() == null ? "" : properties.cron().strip();
        if (CronExpression.isValidExpression(cron)) {
            return cron;
        }
        log.warn("discord youtube notifications: invalid time setting, using {}", DEFAULT_CRON);
        return DEFAULT_CRON;
    }

    ZoneId zone() {
        return CodeNotifier.zoneOf(notify.zone());
    }

    void scheduled() {
        try {
            notifyVideos();
        } catch (RuntimeException e) {
            // 다음 확인 때 다시 한다. 예외 메시지에 웹후크 주소가 들어 있을 수 있어서 종류만 남긴다
            log.warn("discord youtube notification failed: {}", e.getClass().getSimpleName());
        }
    }

    /** 같은 제목의 영상들 (일반 영상과 쇼츠). 알릴 때는 대표 하나를 보내고 모두 기억한다 */
    private record Group(YoutubeFeed.Video main, List<String> ids) {
    }

    /** 새 영상을 알리고, 알린 영상 수를 돌려준다 (꺼져 있거나 목록을 받지 못했거나 보낼 것이 없으면 0) */
    int notifyVideos() {
        if (!enabled()) {
            return 0;
        }
        String channel = channel();
        Optional<List<YoutubeFeed.Video>> videos = feed.videos(channel);
        if (videos.isEmpty()) {
            if (!failing) {
                log.warn("youtube feed unavailable, will try again at the next check");
                failing = true;
            }
            return 0;
        }
        if (failing) {
            log.info("youtube feed available again");
            failing = false;
        }
        Set<String> seen = notified.seen(channel);
        Instant now = clock.instant();
        if (seen.isEmpty()) {
            // 처음 켤 때: 지금 올라와 있는 영상은 알리지 않고 기억만 한다 (빈 목록이면 다음에 받은 목록이 처음이 된다)
            notified.add(channel, videos.get().stream().map(YoutubeFeed.Video::id).toList(), now);
            if (!videos.get().isEmpty()) {
                log.info("discord youtube notifications: remembered {} videos already on the channel", videos.get().size());
            }
            return 0;
        }
        List<Group> fresh = new ArrayList<>();
        for (Group group : groups(videos.get())) {
            if (group.ids().stream().anyMatch(seen::contains)) {
                // 이미 알린 영상의 쇼츠가 나중에 올라왔으면 그것도 기억만 한다
                List<String> rest = group.ids().stream().filter(id -> !seen.contains(id)).toList();
                if (!rest.isEmpty()) {
                    notified.add(channel, rest, now);
                }
            } else if (recent(group.main(), now)) {
                fresh.add(group);
            }
        }
        // 오래된 것부터 보낸다
        fresh.sort(Comparator.comparing(group -> group.main().published(), Comparator.nullsLast(Comparator.naturalOrder())));
        int sent = 0;
        for (int i = 0; i < fresh.size(); i++) {
            if ((i > 0 && !DiscordWebhook.pause(pause)) || !webhook.post(payload(fresh.get(i).main()))) {
                break;
            }
            notified.add(channel, fresh.get(i).ids(), clock.instant());
            sent++;
        }
        if (sent > 0) {
            log.info("discord youtube notification sent: {} new videos", sent);
        }
        return sent;
    }

    /** 제목이 맞는 영상을 제목별로 묶는다 (최신 먼저). 대표는 일반 영상, 없으면 가장 최근 쇼츠 */
    private List<Group> groups(List<YoutubeFeed.Video> videos) {
        Map<String, List<YoutubeFeed.Video>> byTitle = new LinkedHashMap<>();
        for (YoutubeFeed.Video video : videos) {
            String key = normalize(video.title());
            if (matches(key)) {
                // 제목이 비어 있으면 묶지 않는다
                byTitle.computeIfAbsent(key.isEmpty() ? video.id() : key, ignored -> new ArrayList<>()).add(video);
            }
        }
        List<Group> groups = new ArrayList<>();
        for (List<YoutubeFeed.Video> same : byTitle.values()) {
            YoutubeFeed.Video main = same.stream().filter(video -> !video.shorts()).findFirst().orElse(same.getFirst());
            groups.add(new Group(main, same.stream().map(YoutubeFeed.Video::id).toList()));
        }
        return groups;
    }

    private boolean matches(String normalizedTitle) {
        return matches(normalizedTitle, keywords);
    }

    /** 제목(띄어쓰기를 뺀 소문자)에 낱말 하나라도 들어 있는지. 낱말이 없으면 모든 영상 */
    static boolean matches(String normalizedTitle, List<String> keywords) {
        return keywords.isEmpty() || keywords.stream().anyMatch(normalizedTitle::contains);
    }

    /** 제목 비교용: 띄어쓰기를 빼고 소문자로 */
    public static boolean titleMatches(String title, List<String> keywords) {
        return matches(normalize(title), keywords);
    }

    /** 올라온 때를 모르면 알린다 (처음 켤 때 기억한 영상과 이미 알린 영상은 이미 빠졌다) */
    private boolean recent(YoutubeFeed.Video video, Instant now) {
        Duration maxAge = properties.maxAge() == null ? Duration.ofDays(3) : properties.maxAge();
        return video.published() == null || !video.published().isBefore(now.minus(maxAge));
    }

    /** "limbus, 림버스" → [limbus, 림버스] (대소문자·띄어쓰기 무시) */
    public static List<String> keywords(String setting) {
        List<String> out = new ArrayList<>();
        for (String keyword : (setting == null ? "" : setting).split(",")) {
            String key = normalize(keyword);
            if (!key.isEmpty()) {
                out.add(key);
            }
        }
        return List.copyOf(out);
    }

    public static String normalize(String text) {
        return text == null ? "" : text.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
    }

    private Map<String, Object> payload(YoutubeFeed.Video video) {
        String text = NAME + " 새 영상이 올라왔어요" + (video.title().isEmpty() ? "" : ": " + CodeNotifier.escape(video.title()));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("username", "워프럭");
        // 링크를 따로 한 줄에 둔다: 디스코드가 영상(제목·썸네일·재생)으로 보여 준다
        payload.put("content", (role == null ? "" : "<@&" + role + "> ") + text + "\n" + video.url());
        // 정해 둔 역할만 부른다. 제목에 @everyone 같은 글자가 있어도 아무도 부르지 않는다
        payload.put("allowed_mentions", role == null
                ? Map.of("parse", List.of())
                : Map.of("parse", List.of(), "roles", List.of(role)));
        return payload;
    }
}
