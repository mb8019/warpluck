package io.github.mb8019.warpluck.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;

class FixedWindowRateLimiterTest {

    @Test
    void allowsUpToTheLimitPerKey() {
        FixedWindowRateLimiter limiter = new FixedWindowRateLimiter(3);
        assertThat(limiter.tryAcquire("a")).isTrue();
        assertThat(limiter.tryAcquire("a")).isTrue();
        assertThat(limiter.tryAcquire("a")).isTrue();
        assertThat(limiter.tryAcquire("a")).isFalse();
        // 다른 키는 따로 센다
        assertThat(limiter.tryAcquire("b")).isTrue();
    }

    @Test
    void aRequestCanSpendSeveralAtOnce() {
        FixedWindowRateLimiter limiter = new FixedWindowRateLimiter(10);
        assertThat(limiter.tryAcquire("a", 8)).isTrue();
        // 남은 것보다 많이 쓰려 하면 거절하고, 그 뒤에도 창이 끝날 때까지 막힌다
        assertThat(limiter.tryAcquire("a", 8)).isFalse();
        assertThat(limiter.tryAcquire("a", 1)).isFalse();
    }

    @Test
    void theWindowCanBeShorterOrLongerThanAMinute() throws InterruptedException {
        FixedWindowRateLimiter limiter = new FixedWindowRateLimiter(1, Duration.ofMillis(150));
        assertThat(limiter.tryAcquire("a")).isTrue();
        assertThat(limiter.tryAcquire("a")).isFalse();
        Thread.sleep(250);
        assertThat(limiter.tryAcquire("a")).isTrue();
    }
}
