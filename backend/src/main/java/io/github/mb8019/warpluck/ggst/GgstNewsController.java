package io.github.mb8019.warpluck.ggst;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import io.github.mb8019.warpluck.config.UserFacingException;

/** 길티기어 -Strive- 새소식 (받아 둔 것만 돌려주므로 요청이 많아도 바깥에 묻지 않는다) */
@RestController
public class GgstNewsController {

    private final GgstNewsService service;
    private final GgstNewsProperties properties;

    public GgstNewsController(GgstNewsService service, GgstNewsProperties properties) {
        this.service = service;
        this.properties = properties;
    }

    @GetMapping("/api/ggst/news")
    public GgstNews news() {
        if (!properties.enabled()) {
            throw new UserFacingException(HttpStatus.SERVICE_UNAVAILABLE, "지금은 길티기어 새소식을 볼 수 없어요.");
        }
        return service.news();
    }
}
