package io.github.mb8019.warpluck.config;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

/** 키(IP)별 고정 창 요청 제한 (기본 1분). 서버 한 대 기준이며, 여러 대로 늘리면 Redis로 옮긴다. */
public class FixedWindowRateLimiter {

    private final Cache<String, AtomicInteger> windows;
    private final int limit;

    public FixedWindowRateLimiter(int limitPerMinute) {
        this(limitPerMinute, Duration.ofMinutes(1));
    }

    /** window 동안 키마다 limit번까지 */
    public FixedWindowRateLimiter(int limit, Duration window) {
        this.limit = limit;
        this.windows = Caffeine.newBuilder()
                .expireAfterWrite(window)
                .maximumSize(100_000)
                .build();
    }

    public boolean tryAcquire(String key) {
        return tryAcquire(key, 1);
    }

    /** 한 요청이 일을 여러 번 시킬 때 그만큼(cost)을 한꺼번에 쓴다 */
    public boolean tryAcquire(String key, int cost) {
        return windows.get(key, ignored -> new AtomicInteger()).addAndGet(cost) <= limit;
    }
}
