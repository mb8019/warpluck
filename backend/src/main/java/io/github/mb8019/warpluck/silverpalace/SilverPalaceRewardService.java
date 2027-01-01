package io.github.mb8019.warpluck.silverpalace;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import io.github.mb8019.warpluck.broadcast.BroadcastProperties;
import io.github.mb8019.warpluck.notify.SilverPalaceRewardNotifier;
import io.github.mb8019.warpluck.silverpalace.SilverPalaceRewardList.Reward;

/**
 * 실버 팰리스 보상 소식. 공식 유튜브 채널의 게시물 탭을 refresh(기본 30분)마다 받아 보상 글을 읽어 두고, 화면은 받아 둔 것을 본다.
 * 공식 사이트 공지에 없이 유튜브 게시물에만 올라오는 보상이 있다 (2026-12-31의 추가 사과 보상).
 * checkEvery마다 디스코드 알림에 넘긴다 (새 글, 마감 하루 전. 알림이 한 번씩만 보내고 밤에는 미룬다)
 */
@Component
public class SilverPalaceRewardService implements SchedulingConfigurer {

    private static final Logger log = LoggerFactory.getLogger(SilverPalaceRewardService.class);
    private static final int PAGE_MAX = 4 * 1024 * 1024;
    /** 유튜브가 확인 페이지로 돌려보내거나 너무 자주 묻는다고 하면 이만큼 쉰다 */
    static final Duration PAUSE = Duration.ofHours(6);
    /** 기한이 적히지 않은 보상은 올라온 지 이만큼까지만 보여 준다 */
    static final Duration UNDATED = Duration.ofDays(14);

    private record State(List<Reward> rewards, Instant checkedAt, boolean stale) {
    }

    private final RestClient restClient;
    private final SilverPalaceRewardProperties properties;
    private final BroadcastProperties youtube;
    private final SilverPalaceRewardNotifier notifier;
    private final SilverPalaceRewardStore store;
    private final Clock clock;
    private volatile State state = new State(List.of(), null, false);
    private volatile Instant pausedUntil;
    private boolean loaded;

    @Autowired
    public SilverPalaceRewardService(RestClient broadcastRestClient, SilverPalaceRewardProperties properties, BroadcastProperties youtube,
            SilverPalaceRewardNotifier notifier, SilverPalaceRewardStore store) {
        this(broadcastRestClient, properties, youtube, notifier, store, Clock.systemUTC());
    }

    SilverPalaceRewardService(RestClient restClient, SilverPalaceRewardProperties properties, BroadcastProperties youtube,
            SilverPalaceRewardNotifier notifier, SilverPalaceRewardStore store, Clock clock) {
        this.restClient = restClient;
        this.properties = properties;
        this.youtube = youtube;
        this.notifier = notifier;
        this.store = store;
        this.clock = clock;
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        if (properties.enabled()) {
            registrar.addFixedDelayTask(new FixedDelayTask(this::scheduled, properties.checkEvery(), Duration.ofSeconds(25)));
        }
    }

    void scheduled() {
        try {
            tick();
        } catch (RuntimeException e) {
            log.warn("silver palace reward check failed: {}", e.getClass().getSimpleName());
        }
    }

    /** 받을 때가 됐으면(또는 지난번에 못 받았으면) 받고, 받을 수 있는 보상을 알림에 넘긴다 */
    void tick() {
        if (!properties.enabled()) {
            return;
        }
        Instant now = clock.instant();
        if (!loaded) {
            // 서버를 켠 뒤 처음: 적어 둔 것부터 (페이지에서 밀려난 글을 잊지 않게)
            state = new State(store.load(now), null, false);
            loaded = true;
        }
        State current = state;
        boolean due = current.checkedAt() == null || current.stale() || !now.isBefore(current.checkedAt().plus(properties.refresh()));
        if (due && (pausedUntil == null || !now.isBefore(pausedUntil))) {
            refresh(now);
        }
        if (properties.alerts()) {
            notifier.announce(open(state, now).stream()
                    .map(reward -> new SilverPalaceRewardNotifier.Alert(reward.id(), reward.kind(), reward.title(), reward.items(), reward.codes(),
                            reward.postedAt(), reward.from(), reward.until(), reward.url()))
                    .toList());
        }
    }

    private void refresh(Instant now) {
        State current = state;
        SilverPalacePosts.Page page = fetch(now);
        if (page == null) {
            state = new State(current.rewards(), current.checkedAt(), true);
            if (!current.stale()) {
                log.info("silver palace rewards: youtube posts unavailable");
            }
            return;
        }
        state = new State(merge(current.rewards(), page), now, false);
        try {
            store.save(state.rewards(), now);
        } catch (RuntimeException e) {
            // 적지 못해도 화면과 알림은 그대로 된다 (다음에 받을 때 다시 적는다)
            log.warn("silver palace rewards not stored: {}", e.getClass().getSimpleName());
        }
    }

    /**
     * 새로 받은 글에 지난번에 받은 것을 더한다
     * <ul>
     * <li>올라온 때: "1 day ago"는 하루에서 이틀 사이라는 뜻이라, 받을 때마다 구한 어림 가운데 가장 이른 것이 실제에 가장 가깝다
     * <li>페이지에는 최근 글 열 개쯤만 있다: 기한이 적힌 보상은 페이지에서 밀려나도 기한까지 지킨다.
     * 페이지에 있는데 이제 보상 글이 아니면(고친 글) 뺀다
     * </ul>
     */
    static List<Reward> merge(List<Reward> before, SilverPalacePosts.Page page) {
        Map<String, Reward> out = new LinkedHashMap<>();
        page.rewards().forEach(reward -> out.put(reward.id(), reward));
        for (Reward old : before) {
            Reward now = out.get(old.id());
            if (now == null) {
                if (old.until() != null && !page.shown().contains(old.id())) {
                    out.put(old.id(), old);
                }
            } else if (now.postedAt() != null && old.postedAt() != null && old.postedAt().isBefore(now.postedAt())) {
                out.put(old.id(), new Reward(now.id(), now.kind(), now.title(), now.items(), now.codes(), old.postedAt(), now.from(), now.until(), now.url()));
            }
        }
        return List.copyOf(out.values());
    }

    public boolean enabled() {
        return properties.enabled();
    }

    /** 화면에 줄 보상 (받아 둔 것 중 아직 받을 수 있는 것, 새 글부터) */
    public SilverPalaceRewardList rewards() {
        State current = state;
        return new SilverPalaceRewardList(open(current, clock.instant()), current.checkedAt(), current.stale() && current.checkedAt() != null);
    }

    private static List<Reward> open(State current, Instant now) {
        return current.rewards().stream()
                .filter(reward -> reward.until() != null ? reward.until().isAfter(now)
                        : reward.postedAt() != null && reward.postedAt().isAfter(now.minus(UNDATED)))
                .toList();
    }

    /** 게시물 탭의 보상 글. 받지 못하면 null */
    private SilverPalacePosts.Page fetch(Instant now) {
        String base = youtube.youtubeUrl() == null ? "" : youtube.youtubeUrl().strip().replaceAll("/+$", "");
        String channel = youtube.youtubeChannels().getOrDefault("silverpalace", "").strip();
        if (!base.matches("https?://[^\\s?#]+") || !channel.matches("UC[A-Za-z0-9_-]{22}")) {
            return null;
        }
        try {
            String html = restClient.get().uri(URI.create(base + "/channel/" + channel + "/posts?hl=en&gl=US"))
                    .header("Accept-Language", "en")
                    .exchange((request, response) -> {
                        int status = response.getStatusCode().value();
                        if (response.getStatusCode().is3xxRedirection() || status == 429) {
                            pausedUntil = now.plus(PAUSE);
                            log.info("silver palace rewards: youtube asked to verify ({}), waiting {}h", status, PAUSE.toHours());
                            return null;
                        }
                        if (!response.getStatusCode().is2xxSuccessful()) {
                            return null;
                        }
                        try (var in = response.getBody()) {
                            return new String(in.readNBytes(PAGE_MAX), StandardCharsets.UTF_8);
                        }
                    });
            return SilverPalacePosts.parse(html, channel, now);
        } catch (RestClientException | IllegalArgumentException e) {
            log.debug("silver palace rewards unavailable: {}", e.getClass().getSimpleName());
            return null;
        }
    }
}
