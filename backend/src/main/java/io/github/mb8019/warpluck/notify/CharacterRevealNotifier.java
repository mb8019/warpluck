package io.github.mb8019.warpluck.notify;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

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
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import io.github.mb8019.warpluck.config.Josa;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 새 캐릭터 공개(버전 초·말에 다음 버전 캐릭터를 처음 알리는 공식 글)를 리딤코드 알림과 같은 디스코드 웹후크로 알린다.
 * "@스타레일 붕괴: 스타레일 새 캐릭터 펄이 공개됐어요" + 글 제목·한마디·캐릭터 그림 + 글 링크. 어떤 글을 고르는지는 {@link CharacterReveals}.
 * <ul>
 * <li>글마다 한 번 알린다. 올라온 지 maxAge(기본 2일)가 지난 글은 알리지 않고 기억만 한다 (처음 켤 때 지난 공개를 몰아 보내지 않게)
 * <li>정한 때(기본 오전 9시부터 밤 11시까지 10분마다)에만 확인한다. 밤에 올라온 글은 아침 9시에 알린다
 * <li>디스코드가 받지 못하면 알린 것으로 치지 않아서 다음 확인 때 다시 보낸다. 한 게임의 소식을 받지 못해도 다른 게임은 알린다
 * </ul>
 */
@Component
public class CharacterRevealNotifier implements SchedulingConfigurer {

    private static final Logger log = LoggerFactory.getLogger(CharacterRevealNotifier.class);
    static final String SOURCE = "character-reveal";
    static final String DEFAULT_CRON = "0 3/10 9-23 * * *";
    static final int QUIET_UNTIL_HOUR = 9;
    /** 한 번에 받는 소식 수 (공개 글은 최근 것만 보면 된다) */
    static final int PAGE_SIZE = 20;
    /** HoYoLAB 게임 번호 */
    private static final Map<String, Integer> GIDS = Map.of("genshin", 2, "starrail", 6, "zzz", 8);
    private static final List<String> HOYO = List.of("genshin", "starrail", "zzz");

    /** 알림에 쓰는 게임 이름·색 (리딤코드 알림과 같다) */
    private record Target(String name, int color) {
    }

    private static final Map<String, Target> TARGETS = Map.of(
            "genshin", new Target("원신", 0xf1c96b),
            "starrail", new Target("붕괴: 스타레일", 0x9cc8f5),
            "zzz", new Target("젠레스 존 제로", 0xd6ef4f),
            "wuwa", new Target("명조", 0x6ad3c6),
            "silverpalace", new Target("실버 팰리스", 0xc9d2e8));

    private final RestClient restClient;
    private final YoutubeFeed feed;
    private final NotifiedNews notified;
    private final DiscordWebhook webhook;
    private final CodeNotifyProperties notify;
    private final CharacterRevealProperties properties;
    private final Clock clock;
    private final Duration pause;
    private final Map<String, String> roles;
    /** 받지 못한 출처 (같은 문제를 10분마다 다시 남기지 않는다) */
    private final Set<String> unavailable = new HashSet<>();

    @Autowired
    public CharacterRevealNotifier(RestClient revealRestClient, YoutubeFeed feed, NotifiedNews notified, RestClient notifyRestClient,
            CodeNotifyProperties notify, CharacterRevealProperties properties) {
        this(revealRestClient, feed, notified, notifyRestClient, notify, properties, Clock.systemUTC(), CodeNotifier.PAUSE);
    }

    CharacterRevealNotifier(RestClient restClient, YoutubeFeed feed, NotifiedNews notified, RestClient webhookClient,
            CodeNotifyProperties notify, CharacterRevealProperties properties, Clock clock, Duration pause) {
        this.restClient = restClient;
        this.feed = feed;
        this.notified = notified;
        this.webhook = new DiscordWebhook(webhookClient, notify.discordWebhookUrl());
        this.notify = notify;
        this.properties = properties;
        this.clock = clock;
        this.pause = pause;
        this.roles = CodeNotifier.roles(notify.discordRoles()).ids();
    }

    private boolean enabled() {
        return notify.enabled() && properties.enabled();
    }

    /** 켜져 있는지 시작할 때 한 번 알린다 */
    @EventListener(ApplicationReadyEvent.class)
    void announce() {
        if (enabled()) {
            log.info("discord character reveal notifications on ({} {}, wuwa {}, silver palace {})", cron(), zone(),
                    wuwaChannel() == null ? "off" : "youtube " + (feed.usesApi() ? "api" : "rss"),
                    silverPalaceChannel() == null ? "off" : "youtube " + (feed.usesApi() ? "api" : "rss"));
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
        log.warn("discord character reveal notifications: invalid time setting, using {}", DEFAULT_CRON);
        return DEFAULT_CRON;
    }

    private ZoneId zone() {
        return CodeNotifier.zoneOf(notify.zone());
    }

    void scheduled() {
        try {
            check();
        } catch (RuntimeException e) {
            // 다음 확인 때 다시 한다. 예외 메시지에 주소가 들어 있을 수 있어서 종류만 남긴다
            log.warn("discord character reveal check failed: {}", e.getClass().getSimpleName());
        }
    }

    /** 새 공개 글을 찾아 알리고, 보낸 글 수를 돌려준다 */
    int check() {
        if (!enabled()) {
            return 0;
        }
        Instant now = clock.instant();
        if (now.atZone(zone()).getHour() < QUIET_UNTIL_HOUR) {
            return 0;
        }
        List<CharacterReveals.Reveal> reveals = new ArrayList<>();
        for (String game : HOYO) {
            List<CharacterReveals.Reveal> found = hoyolab(game);
            if (available(game, found != null)) {
                reveals.addAll(found);
            }
        }
        String channel = wuwaChannel();
        if (channel != null) {
            Optional<List<YoutubeFeed.Video>> videos = feed.videos(channel);
            if (available("wuwa", videos.isPresent())) {
                videos.get().stream().map(CharacterReveals::youtube).filter(reveal -> reveal != null).forEach(reveals::add);
            }
        }
        String silverPalace = silverPalaceChannel();
        if (silverPalace != null) {
            Optional<List<YoutubeFeed.Video>> videos = feed.videos(silverPalace);
            if (available("silverpalace", videos.isPresent())) {
                videos.get().stream().map(CharacterReveals::silverPalace).filter(reveal -> reveal != null).forEach(reveals::add);
            }
        }
        reveals.sort(Comparator.comparing(CharacterReveals.Reveal::postedAt, Comparator.nullsFirst(Comparator.naturalOrder())));

        Set<String> seen = notified.seen(SOURCE);
        Instant oldest = now.minus(properties.maxAge());
        int sent = 0;
        for (CharacterReveals.Reveal reveal : reveals) {
            if (seen.contains(reveal.key())) {
                continue;
            }
            if (reveal.nameKey() != null && seen.contains(reveal.nameKey())) {
                // 이미 알린 캐릭터의 다른 글 (쇼츠와 일반 영상 등): 이 글도 기억만 한다
                remember(reveal, seen, now);
                continue;
            }
            if (reveal.postedAt() == null || reveal.postedAt().isBefore(oldest)) {
                remember(reveal, seen, now);
                continue;
            }
            if (reveal.name() == null && "genshin".equals(reveal.game())) {
                // 원신 이름은 요약에 없으면 글 전체에서 찾는다 (못 찾으면 이름 없이 제목만 알린다)
                String name = CharacterReveals.genshinNameFromPost(get(postUri(reveal.id())));
                reveal = name == null ? reveal : reveal.withName(name);
                if (reveal.nameKey() != null && seen.contains(reveal.nameKey())) {
                    remember(reveal, seen, now);
                    continue;
                }
            }
            if ((sent > 0 && !DiscordWebhook.pause(pause)) || !webhook.post(payload(reveal))) {
                break;
            }
            remember(reveal, seen, clock.instant());
            sent++;
            log.info("discord character reveal notification sent: {}", reveal.key());
        }
        return sent;
    }

    private void remember(CharacterReveals.Reveal reveal, Set<String> seen, Instant at) {
        notified.add(SOURCE, reveal.key(), at);
        seen.add(reveal.key());
        if (reveal.nameKey() != null) {
            notified.add(SOURCE, reveal.nameKey(), at);
            seen.add(reveal.nameKey());
        }
    }

    /** 받았는지 남긴다: 받지 못하게 됐을 때와 다시 받게 됐을 때만 한 줄씩 */
    private boolean available(String source, boolean ok) {
        synchronized (unavailable) {
            if (ok && unavailable.remove(source)) {
                log.info("character reveals for {} available again", source);
            } else if (!ok && unavailable.add(source)) {
                log.warn("character reveals for {} unavailable, will try again at the next check", source);
            }
        }
        return ok;
    }

    /** HoYoLAB 최근 "정보" 소식에서 공개 글. 받지 못하면 null */
    private List<CharacterReveals.Reveal> hoyolab(String game) {
        String base = base();
        if (base == null) {
            return null;
        }
        URI uri = UriComponentsBuilder.fromUriString(base + "/community/post/wapi/getNewsList")
                .queryParam("gids", GIDS.get(game))
                .queryParam("page_size", PAGE_SIZE)
                .queryParam("type", 3)
                .build()
                .toUri();
        return CharacterReveals.hoyolab(game, get(uri));
    }

    private URI postUri(String postId) {
        String base = base();
        return base == null ? null : UriComponentsBuilder.fromUriString(base + "/community/post/wapi/getPostFull")
                .queryParam("post_id", postId)
                .queryParam("read", 1)
                .build()
                .toUri();
    }

    private String base() {
        String value = properties.hoyolabUrl() == null ? "" : properties.hoyolabUrl().strip();
        if (!value.matches("https?://[^\\s?#]+")) {
            return null;
        }
        return value.replaceAll("/+$", "");
    }

    private String wuwaChannel() {
        String value = properties.wuwaChannelId() == null ? "" : properties.wuwaChannelId().strip();
        return value.matches("UC[A-Za-z0-9_-]{22}") ? value : null;
    }

    private String silverPalaceChannel() {
        String value = properties.silverPalaceChannelId() == null ? "" : properties.silverPalaceChannelId().strip();
        return value.matches("UC[A-Za-z0-9_-]{22}") ? value : null;
    }

    private JsonNode get(URI uri) {
        if (uri == null) {
            return null;
        }
        try {
            // 한국어 소식을 받는다. JSON은 UTF-8이라 바이트로 받아 읽는다
            byte[] body = restClient.get().uri(uri).header("x-rpc-language", "ko-kr").retrieve().body(byte[].class);
            return body == null ? null : JsonMapper.shared().readTree(body);
        } catch (RestClientException | JacksonException | IllegalArgumentException e) {
            log.debug("character reveal source unavailable: {}", e.getClass().getSimpleName());
            return null;
        }
    }

    private Map<String, Object> payload(CharacterReveals.Reveal reveal) {
        Target target = TARGETS.get(reveal.game());
        String role = roles.get(reveal.game());
        // 실버 팰리스는 처음 알리는 글이 아니라 캐릭터 PV라서 말을 달리한다 (이름은 영어 채널의 영어 이름)
        String text = "silverpalace".equals(reveal.game())
                ? target.name() + " 캐릭터 PV가 올라왔어요 (" + CodeNotifier.escape(reveal.name()) + ")"
                : target.name() + " 새 캐릭터" + (reveal.name() == null ? "가" : " " + Josa.subject(CodeNotifier.escape(reveal.name()))) + " 공개됐어요";
        Map<String, Object> embed = new LinkedHashMap<>();
        embed.put("title", CharacterReveals.cut(reveal.title(), 200));
        if (reveal.url() != null && reveal.url().matches("https://[^\\s]+")) {
            embed.put("url", reveal.url());
        }
        embed.put("color", target.color());
        if (reveal.quote() != null && !reveal.quote().isBlank()) {
            embed.put("description", CodeNotifier.escape(reveal.quote()));
        }
        if (reveal.image() != null && reveal.image().matches("https://[^\\s]+")) {
            embed.put("image", Map.of("url", reveal.image()));
        }
        embed.put("footer", Map.of("text", switch (reveal.game()) {
            case "wuwa" -> "명조 한국 공식 유튜브";
            case "silverpalace" -> "실버 팰리스 공식 유튜브";
            default -> "HoYoLAB 공식 소식";
        }));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("username", "워프럭");
        payload.put("content", role == null ? text : "<@&" + role + "> " + text);
        payload.put("embeds", List.of(embed));
        // 정해 둔 역할만 부른다. 글에 @everyone 같은 글자가 있어도 아무도 부르지 않는다
        payload.put("allowed_mentions", role == null
                ? Map.of("parse", List.of())
                : Map.of("parse", List.of(), "roles", List.of(role)));
        return payload;
    }
}
