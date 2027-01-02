package io.github.mb8019.warpluck.trickcal;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import io.github.mb8019.warpluck.broadcast.BroadcastProperties;
import io.github.mb8019.warpluck.broadcast.YoutubePosts;
import io.github.mb8019.warpluck.codes.RedeemCodes;
import io.github.mb8019.warpluck.trickcal.TrickcalCoupons.Coupon;

/**
 * 트릭컬 리바이브 쿠폰. 공식 유튜브 채널의 게시물 탭을 refresh(기본 30분)마다 받아 쿠폰을 읽어 두고, 화면과 디스코드 알림은 받아 둔 것을 본다.
 * 페이지에는 최근 글 열 개쯤만 있어서 읽은 쿠폰은 기한까지 DB에 둔다
 */
@Component
public class TrickcalCouponService implements SchedulingConfigurer {

    static final String SLUG = "trickcal";
    private static final Logger log = LoggerFactory.getLogger(TrickcalCouponService.class);

    private record State(List<Coupon> coupons, Instant checkedAt, boolean stale) {
    }

    private final YoutubePosts posts;
    private final TrickcalProperties properties;
    private final TrickcalCouponStore store;
    private final Clock clock;
    private volatile State state = new State(List.of(), null, false);
    private boolean loaded;
    private boolean failing;
    /** 쿠폰 글 같은데 코드를 못 읽어서 로그에 남긴 글 */
    private final Set<String> unread = new HashSet<>();

    @Autowired
    public TrickcalCouponService(RestClient broadcastRestClient, TrickcalProperties properties, BroadcastProperties youtube, TrickcalCouponStore store) {
        this(broadcastRestClient, properties, youtube, store, Clock.systemUTC());
    }

    TrickcalCouponService(RestClient restClient, TrickcalProperties properties, BroadcastProperties youtube, TrickcalCouponStore store, Clock clock) {
        this.posts = new YoutubePosts(restClient, youtube, properties.channelId(), "trickcal coupons");
        this.properties = properties;
        this.store = store;
        this.clock = clock;
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        if (properties.enabled()) {
            registrar.addFixedDelayTask(new FixedDelayTask(this::scheduled, properties.checkEvery(), Duration.ofSeconds(20)));
        }
    }

    void scheduled() {
        try {
            tick();
        } catch (RuntimeException e) {
            log.warn("trickcal coupon check failed: {}", e.getClass().getSimpleName());
        }
    }

    /** 받을 때가 됐으면(또는 지난번에 못 받았으면) 받는다 */
    void tick() {
        if (!properties.enabled()) {
            return;
        }
        Instant now = clock.instant();
        if (!loaded) {
            // 서버를 켠 뒤 처음: 적어 둔 것부터 (페이지에서 밀려난 쿠폰을 잊지 않게)
            state = new State(store.load(now), store.checkedAt(), true);
            loaded = true;
        }
        State current = state;
        boolean due = current.checkedAt() == null || current.stale() || !now.isBefore(current.checkedAt().plus(properties.refresh()));
        if (due && !posts.paused(now)) {
            refresh(now);
        }
    }

    private void refresh(Instant now) {
        State current = state;
        List<YoutubePosts.Post> page = posts.fetch(now);
        if (page == null) {
            state = new State(current.coupons(), current.checkedAt(), true);
            if (!failing) {
                failing = true;
                log.info("trickcal coupons: youtube posts unavailable");
            }
            return;
        }
        failing = false;
        List<Coupon> found = TrickcalCoupons.parse(page, now);
        for (YoutubePosts.Post post : page) {
            // 글의 모양이 바뀌면 알아챌 수 있게 한 번 남긴다
            if (post.text().strip().startsWith("[쿠폰]") && TrickcalCoupons.read(post, now).isEmpty() && unread.add(post.id())) {
                log.warn("trickcal coupons: no code found in post {}", post.id());
            }
        }
        List<Coupon> merged = merge(current.coupons(), found,
                page.stream().map(YoutubePosts.Post::id).collect(Collectors.toSet()));
        state = new State(merged, now, false);
        try {
            store.save(merged, now);
        } catch (RuntimeException e) {
            // 적지 못해도 화면과 알림은 그대로 된다 (다음에 받을 때 다시 적는다)
            log.warn("trickcal coupons not stored: {}", e.getClass().getSimpleName());
        }
    }

    /**
     * 새로 받은 쿠폰에 지난번에 받은 것을 더한다. 페이지에서 밀려난 글의 쿠폰은 지키고, 글이 페이지에 있는데 그 쿠폰이 없어졌으면(고친 글) 뺀다.
     * 올라온 때는 받을 때마다 구한 어림("4 days ago") 가운데 가장 이른 것을 쓴다. 코드만 다시 적은 새 글이 남고 보상·기한이 적힌 처음 글이
     * 밀려났을 때를 위해, 새로 읽은 것에 없는 보상·기한은 전에 읽은 것으로 채운다
     */
    static List<Coupon> merge(List<Coupon> before, List<Coupon> found, Set<String> shown) {
        Map<String, Coupon> out = new LinkedHashMap<>();
        found.forEach(coupon -> out.put(coupon.code(), coupon));
        for (Coupon old : before) {
            Coupon now = out.get(old.code());
            if (now == null) {
                if (!shown.contains(old.postId())) {
                    out.put(old.code(), old);
                }
            } else {
                Instant postedAt = now.postedAt() == null || old.postedAt() != null && old.postedAt().isBefore(now.postedAt()) ? old.postedAt() : now.postedAt();
                out.put(old.code(), new Coupon(now.code(), now.rewards().isEmpty() ? old.rewards() : now.rewards(),
                        now.expires() == null ? old.expires() : now.expires(), now.postId(), now.url(), postedAt));
            }
        }
        return newestFirst(out.values().stream().toList());
    }

    static List<Coupon> newestFirst(List<Coupon> coupons) {
        return coupons.stream().sorted(Comparator.comparing(Coupon::postedAt, Comparator.nullsLast(Comparator.reverseOrder()))).toList();
    }

    /** 지금 쓸 수 있는 쿠폰 (받아 둔 것만 본다: 바깥에 묻는 것은 tick뿐이다) */
    public RedeemCodes codes() {
        State current = state;
        Instant now = clock.instant();
        List<RedeemCodes.Code> live = current.coupons().stream().filter(coupon -> coupon.until().isAfter(now))
                .map(coupon -> new RedeemCodes.Code(coupon.code(), coupon.rewards(), properties.redeemUrl(), coupon.expires(), coupon.url()))
                .toList();
        return new RedeemCodes(SLUG, true, live, current.checkedAt(), current.checkedAt() != null && current.stale());
    }
}
