package io.github.mb8019.warpluck.limbus;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import io.github.mb8019.warpluck.notify.LimbusRewardNotifier;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * 림버스 컴퍼니 우편 보상. 스팀 공지 한국어판을 refresh(기본 30분)마다 받아 보상을 읽어 두고, 화면은 받아 둔 것을 본다.
 * checkEvery마다 받을 수 있는 보상을 디스코드 알림에 넘긴다 (새 보상, 마감 하루 전. 알림이 한 번씩만 보내고 밤에는 미룬다)
 */
@Component
public class LimbusRewardService implements SchedulingConfigurer {

    private static final Logger log = LoggerFactory.getLogger(LimbusRewardService.class);

    private record State(List<LimbusRewards.Reward> rewards, Instant checkedAt, boolean stale) {
    }

    private final RestClient restClient;
    private final LimbusRewardProperties properties;
    private final LimbusRewardNotifier notifier;
    private final Clock clock;
    private volatile State state = new State(List.of(), null, false);

    @Autowired
    public LimbusRewardService(RestClient steamRestClient, LimbusRewardProperties properties, LimbusRewardNotifier notifier) {
        this(steamRestClient, properties, notifier, Clock.systemUTC());
    }

    LimbusRewardService(RestClient restClient, LimbusRewardProperties properties, LimbusRewardNotifier notifier, Clock clock) {
        this.restClient = restClient;
        this.properties = properties;
        this.notifier = notifier;
        this.clock = clock;
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        if (properties.enabled()) {
            registrar.addFixedDelayTask(new FixedDelayTask(this::scheduled, properties.checkEvery(), java.time.Duration.ofSeconds(20)));
        }
    }

    void scheduled() {
        try {
            tick();
        } catch (RuntimeException e) {
            log.warn("limbus reward check failed: {}", e.getClass().getSimpleName());
        }
    }

    /** 받을 때가 됐으면(또는 지난번에 못 받았으면) 받고, 받을 수 있는 보상을 알림에 넘긴다 */
    void tick() {
        if (!properties.enabled()) {
            return;
        }
        Instant now = clock.instant();
        State current = state;
        if (current.checkedAt() == null || current.stale() || !now.isBefore(current.checkedAt().plus(properties.refresh()))) {
            refresh(now);
        }
        if (properties.alerts()) {
            notifier.announce(claimable(state, now).stream()
                    .map(reward -> new LimbusRewardNotifier.Alert(reward.id(), reward.name(), reward.items(), reward.target(), reward.from(),
                            reward.until(), reward.notice(), reward.url()))
                    .toList());
        }
    }

    void refresh(Instant now) {
        State current = state;
        List<LimbusRewards.Reward> rewards = fetch();
        if (rewards == null) {
            state = new State(current.rewards(), current.checkedAt(), true);
            log.info("limbus rewards: steam events unavailable");
            return;
        }
        state = new State(rewards, now, false);
    }

    /** 화면에 줄 보상 (받아 둔 것 중 아직 받을 수 있는 것) */
    public LimbusRewardList rewards() {
        State current = state;
        List<LimbusRewardList.Reward> rewards = claimable(current, clock.instant()).stream()
                .map(reward -> new LimbusRewardList.Reward(reward.id(), reward.name(), reward.items(), reward.target(), reward.from(),
                        reward.until(), reward.notice(), reward.url()))
                .toList();
        return new LimbusRewardList(rewards, current.checkedAt(), current.stale() && current.checkedAt() != null);
    }

    private static List<LimbusRewards.Reward> claimable(State current, Instant now) {
        return current.rewards().stream()
                .filter(reward -> reward.until().isAfter(now))
                .sorted(Comparator.comparing(LimbusRewards.Reward::until).thenComparing(LimbusRewards.Reward::id))
                .toList();
    }

    /** 최근 공지의 보상. 받지 못하면 null */
    private List<LimbusRewards.Reward> fetch() {
        try {
            URI uri = UriComponentsBuilder.fromUriString(properties.steamEventsUrl().strip())
                    .queryParam("clan_accountid", 0)
                    .queryParam("appid", properties.appId())
                    .queryParam("offset", 0)
                    .queryParam("count", properties.events())
                    .queryParam("l", "koreana")
                    .build()
                    .toUri();
            byte[] body = restClient.get().uri(uri).retrieve().body(byte[].class);
            if (body == null) {
                return null;
            }
            var response = JsonMapper.shared().readTree(body);
            if (!response.path("events").isArray()) {
                return null;
            }
            return List.copyOf(LimbusRewards.parse(response, properties.appId()));
        } catch (RestClientException | JacksonException | IllegalArgumentException | NullPointerException e) {
            log.debug("limbus rewards unavailable: {}", e.getClass().getSimpleName());
            return null;
        }
    }
}
