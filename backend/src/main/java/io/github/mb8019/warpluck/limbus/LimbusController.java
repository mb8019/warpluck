package io.github.mb8019.warpluck.limbus;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.github.mb8019.warpluck.config.UserFacingException;

/** 림버스 컴퍼니 소식 (받아 둔 것만 돌려주므로 요청이 많아도 바깥에 묻지 않는다) */
@RestController
@RequestMapping("/api/limbus")
public class LimbusController {

    private final LimbusNewsService service;
    private final LimbusProperties properties;

    public LimbusController(LimbusNewsService service, LimbusProperties properties) {
        this.service = service;
        this.properties = properties;
    }

    @GetMapping("/news")
    public LimbusNews news() {
        if (!properties.enabled()) {
            throw new UserFacingException(HttpStatus.SERVICE_UNAVAILABLE, "지금은 림버스 컴퍼니 소식을 볼 수 없어요.");
        }
        return service.news();
    }
}
