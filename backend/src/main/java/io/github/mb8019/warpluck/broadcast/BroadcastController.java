package io.github.mb8019.warpluck.broadcast;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import io.github.mb8019.warpluck.config.UserFacingException;

/** 게임별 특별방송 (받아 둔 것만 돌려주므로 요청이 많아도 바깥에 묻지 않는다) */
@RestController
public class BroadcastController {

    private final BroadcastService service;
    private final BroadcastProperties properties;

    public BroadcastController(BroadcastService service, BroadcastProperties properties) {
        this.service = service;
        this.properties = properties;
    }

    @GetMapping("/api/broadcasts/{game}")
    public BroadcastList broadcasts(@PathVariable("game") String game) {
        if (!BroadcastService.GAMES.contains(game)) {
            throw new UserFacingException(HttpStatus.NOT_FOUND, "특별방송 일정이 없는 게임이에요.");
        }
        if (!properties.enabled()) {
            throw new UserFacingException(HttpStatus.SERVICE_UNAVAILABLE, "지금은 특별방송 일정을 볼 수 없어요.");
        }
        return service.list(game);
    }
}
