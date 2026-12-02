package io.github.mb8019.warpluck.maplestory;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import io.github.mb8019.warpluck.config.UserFacingException;

/** 메이플스토리 소식 (받아 둔 것만 돌려주므로 요청이 많아도 넥슨에 묻지 않는다) */
@RestController
@RequestMapping("/api/maplestory")
public class MapleController {

    private final MapleNewsService service;
    private final MapleProperties properties;

    public MapleController(MapleNewsService service, MapleProperties properties) {
        this.service = service;
        this.properties = properties;
    }

    @GetMapping("/news")
    public MapleNews news() {
        if (!properties.enabled()) {
            throw new UserFacingException(HttpStatus.SERVICE_UNAVAILABLE, "지금은 메이플스토리 소식을 볼 수 없어요.");
        }
        return service.news();
    }
}
