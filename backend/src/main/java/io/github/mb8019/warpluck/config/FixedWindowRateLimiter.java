package io.github.mb8019.warpluck.config;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

/** 키(IP)별 1분 고정 창 요청 제한. 서버 한 대 기준이며, 여러 대로 늘리면 Redis로 옮긴다. */
public class FixedWindowRateLimiter {

    private final Cache<String, AtomicInteger> windows = Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofMinutes(1))
            .maximumSize(100_000)
            .build();
    private final int limitPerMinute;

    public FixedWindowRateLimiter(int limitPerMinute) {
        this.limitPerMinute = limitPerMinute;
    }

    public boolean tryAcquire(String key) {
        return windows.get(key, ignored -> new AtomicInteger()).incrementAndGet() <= limitPerMinute;
    }
}
