package io.github.mb8019.warpluck.health;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** 받아 두는 목록들의 상태. 서버 로그를 보지 않고도 무엇이 안 들어오는지 알 수 있다 */
@RestController
public class FeedStatusController {

    private final FeedWatcher watcher;

    public FeedStatusController(FeedWatcher watcher) {
        this.watcher = watcher;
    }

    /** 마지막으로 본 상태 (10분마다 다시 본다). 서버가 막 켜졌으면 빈 목록 */
    @GetMapping("/api/status")
    public FeedStatus status() {
        return watcher.latest();
    }
}
