package io.github.mb8019.warpluck.config;

import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 받아 둔 목록이 오래됐을 때, 화면 요청이 바깥 사이트 응답(몇 초)을 기다리지 않게 뒤에서 다시 받는다.
 * 한 번에 하나만 돌린다: 이미 다시 받는 중이면 새로 시작하지 않는다.
 */
public final class BackgroundRefresh {

    private static final Logger log = LoggerFactory.getLogger(BackgroundRefresh.class);

    private final Executor executor;
    private final AtomicBoolean running = new AtomicBoolean();

    /** 가상 스레드에서 돌린다 */
    public BackgroundRefresh() {
        this(task -> Thread.ofVirtual().name("background-refresh").start(task));
    }

    /** 테스트에서 돌리는 때를 정할 수 있게 */
    public BackgroundRefresh(Executor executor) {
        this.executor = executor;
    }

    /** 다시 받는 중이 아니면 task를 뒤에서 시작한다. 시작했으면 true */
    public boolean start(Runnable task) {
        if (!running.compareAndSet(false, true)) {
            return false;
        }
        try {
            executor.execute(() -> {
                try {
                    task.run();
                } catch (RuntimeException e) {
                    log.warn("background refresh failed: {}", e.getClass().getSimpleName());
                } finally {
                    running.set(false);
                }
            });
            return true;
        } catch (RuntimeException e) {
            // 시작하지 못했으면 다음 요청이 다시 해 볼 수 있게 풀어 둔다
            running.set(false);
            return false;
        }
    }

    public boolean running() {
        return running.get();
    }
}
