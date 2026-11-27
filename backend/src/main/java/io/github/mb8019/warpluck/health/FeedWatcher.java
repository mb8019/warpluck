package io.github.mb8019.warpluck.health;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.stereotype.Component;

import io.github.mb8019.warpluck.notify.FeedOutageNotifier;

/**
 * 받아 두는 목록들이 잘 들어오는지 checkEvery(기본 10분)마다 본다.
 * <ul>
 * <li>못 받기 시작한 목록은 그때를 DB에 적어 둔다 (서버를 다시 켜도 이어서 센다: 배포할 때마다 서버가 다시 켜진다)
 * <li>after(기본 12시간) 넘게 못 받으면 디스코드로 한 번 알린다 (여러 목록이면 한 글로). 다시 받기 시작하면 한 번 알리고 기록을 지운다
 * <li>알리기 전에 다시 받기 시작한 목록(잠깐 끊긴 것)은 조용히 지운다
 * <li>꺼 둔 기능은 못 받는 것으로 치지 않는다
 * <li>마지막으로 본 상태는 GET /api/status가 그대로 준다 (요청마다 다시 보지 않는다)
 * </ul>
 */
@Component
public class FeedWatcher implements SchedulingConfigurer {

    private static final Logger log = LoggerFactory.getLogger(FeedWatcher.class);
    /** 서버가 켜지고 처음 받아 오기를 기다리는 시간 (그 전에 보면 모든 목록이 "아직 못 받음"이다) */
    static final Duration WARM_UP = Duration.ofMinutes(2);

    private final FeedHealth health;
    private final FeedOutages outages;
    private final FeedOutageNotifier notifier;
    private final Clock clock;
    private volatile FeedStatus latest = new FeedStatus(List.of(), null);

    @Autowired
    public FeedWatcher(FeedHealth health, FeedOutages outages, FeedOutageNotifier notifier) {
        this(health, outages, notifier, Clock.systemUTC());
    }

    FeedWatcher(FeedHealth health, FeedOutages outages, FeedOutageNotifier notifier, Clock clock) {
        this.health = health;
        this.outages = outages;
        this.notifier = notifier;
        this.clock = clock;
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        registrar.addFixedDelayTask(new FixedDelayTask(this::scheduled, notifier.checkEvery(), WARM_UP));
    }

    void scheduled() {
        try {
            check();
        } catch (RuntimeException e) {
            // 다음 확인 때 다시 한다. 예외 메시지에 주소가 들어 있을 수 있어서 종류만 남긴다
            log.warn("feed check failed: {}", e.getClass().getSimpleName());
        }
    }

    /** 마지막으로 본 상태 (아직 한 번도 보지 않았으면 빈 목록) */
    public FeedStatus latest() {
        return latest;
    }

    /** 목록들을 보고, 기록을 고치고, 알릴 것을 알린다 */
    FeedStatus check() {
        Instant now = clock.instant();
        List<FeedStatus.Feed> feeds = health.feeds();
        Map<String, FeedStatus.Feed> byId = feeds.stream().collect(Collectors.toMap(FeedStatus.Feed::id, Function.identity(), (a, b) -> a));
        Map<String, FeedOutages.Outage> rows = outages.all();

        // 새로 못 받기 시작한 목록
        for (FeedStatus.Feed feed : feeds) {
            if (feed.failing() && !rows.containsKey(feed.id())) {
                outages.start(feed.id(), now);
                rows.put(feed.id(), new FeedOutages.Outage(now, null));
                log.info("feed {} is not coming in", feed.id());
            }
        }

        // 기록은 있는데 지금은 못 받는 목록이 아닌 것: 다시 받기 시작했거나, 꺼 두었거나, 없어진 목록
        List<String> forget = new ArrayList<>();
        List<FeedStatus.Feed> back = new ArrayList<>();
        for (Map.Entry<String, FeedOutages.Outage> row : rows.entrySet()) {
            FeedStatus.Feed feed = byId.get(row.getKey());
            if (feed != null && feed.failing()) {
                continue;
            }
            // 알린 적이 있고 지금 잘 받고 있으면 "다시 받기 시작했어요"를 보낸다. 그 밖에는 조용히 지운다
            if (row.getValue().alertedAt() != null && feed != null && feed.enabled()) {
                back.add(feed);
            } else {
                forget.add(row.getKey());
            }
        }
        outages.clear(forget);
        forget.forEach(rows::remove);

        // after 넘게 못 받고 있는데 아직 알리지 않은 목록
        List<FeedStatus.Feed> due = feeds.stream()
                .filter(FeedStatus.Feed::failing)
                .filter(feed -> rows.get(feed.id()).alertedAt() == null && !now.isBefore(rows.get(feed.id()).since().plus(notifier.after())))
                .toList();
        if (notifier.enabled() && !notifier.quiet(now)) {
            if (!due.isEmpty() && notifier.alert(due.stream().map(feed -> new FeedOutageNotifier.Down(feed.label(), rows.get(feed.id()).since())).toList(), now)) {
                List<String> ids = due.stream().map(FeedStatus.Feed::id).toList();
                outages.alerted(ids, now);
                ids.forEach(id -> rows.put(id, new FeedOutages.Outage(rows.get(id).since(), now)));
                log.info("discord feed outage notification sent: {}", String.join(", ", ids));
            }
            if (!back.isEmpty() && notifier.recovered(back.stream().map(FeedStatus.Feed::label).toList())) {
                List<String> ids = back.stream().map(FeedStatus.Feed::id).toList();
                outages.clear(ids);
                ids.forEach(rows::remove);
                log.info("discord feed recovery notification sent: {}", String.join(", ", ids));
            }
        }

        List<FeedStatus.Feed> withSince = feeds.stream()
                .map(feed -> feed.failing() && rows.containsKey(feed.id())
                        ? new FeedStatus.Feed(feed.id(), feed.label(), feed.enabled(), feed.checkedAt(), feed.stale(), rows.get(feed.id()).since())
                        : feed)
                .toList();
        FeedStatus status = new FeedStatus(withSince, now);
        latest = status;
        return status;
    }
}
