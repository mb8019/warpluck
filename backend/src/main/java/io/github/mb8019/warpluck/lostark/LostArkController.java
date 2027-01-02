package io.github.mb8019.warpluck.lostark;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.github.mb8019.warpluck.config.UserFacingException;

/** 로스트아크 (받아 둔 것만 돌려준다) */
@RestController
@RequestMapping("/api/lostark")
public class LostArkController {

    private final LostArkNewsService news;
    private final LostArkProperties properties;

    public LostArkController(LostArkNewsService news, LostArkProperties properties) {
        this.news = news;
        this.properties = properties;
    }

    /** 진행 중 이벤트·점검·공지 */
    @GetMapping("/news")
    public LostArkNews news() {
        if (!properties.enabled()) {
            throw new UserFacingException(HttpStatus.SERVICE_UNAVAILABLE, "지금은 로스트아크 소식을 볼 수 없어요.");
        }
        return news.news();
    }
}
