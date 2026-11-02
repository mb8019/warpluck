package io.github.mb8019.warpluck.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayDeque;
import java.util.Queue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

class BackgroundRefreshTest {

    @Test
    void runsOneAtATime() {
        Queue<Runnable> queued = new ArrayDeque<>();
        BackgroundRefresh refresh = new BackgroundRefresh(queued::add);
        AtomicInteger runs = new AtomicInteger();

        assertThat(refresh.start(runs::incrementAndGet)).isTrue();
        // 돌고 있는 동안에는 또 시작하지 않는다
        assertThat(refresh.start(runs::incrementAndGet)).isFalse();
        assertThat(refresh.running()).isTrue();
        assertThat(queued).hasSize(1);

        queued.poll().run();
        assertThat(runs).hasValue(1);
        assertThat(refresh.running()).isFalse();
        // 끝나면 다시 시작할 수 있다
        assertThat(refresh.start(runs::incrementAndGet)).isTrue();
    }

    @Test
    void freesItselfAfterAFailureOrARejectedStart() {
        Queue<Runnable> queued = new ArrayDeque<>();
        BackgroundRefresh refresh = new BackgroundRefresh(queued::add);
        assertThat(refresh.start(() -> {
            throw new IllegalStateException("upstream down");
        })).isTrue();
        queued.poll().run();
        assertThat(refresh.running()).isFalse();

        BackgroundRefresh rejecting = new BackgroundRefresh(task -> {
            throw new java.util.concurrent.RejectedExecutionException("shutting down");
        });
        assertThat(rejecting.start(() -> { })).isFalse();
        assertThat(rejecting.running()).isFalse();
    }

    @Test
    void runsOnAVirtualThreadByDefault() throws InterruptedException {
        CountDownLatch done = new CountDownLatch(1);
        boolean[] virtual = new boolean[1];
        assertThat(new BackgroundRefresh().start(() -> {
            virtual[0] = Thread.currentThread().isVirtual();
            done.countDown();
        })).isTrue();
        assertThat(done.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(virtual[0]).isTrue();
    }
}
