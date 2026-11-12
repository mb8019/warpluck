package io.github.mb8019.warpluck.endgame;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import io.github.mb8019.warpluck.config.UserFacingException;

/** 고난이도 콘텐츠 일정 (받아 둔 것만 돌려주므로 요청이 많아도 바깥에 묻지 않는다). 지금은 스타레일만 */
@RestController
public class EndgameController {

    private final EndgameService service;
    private final EndgameProperties properties;

    public EndgameController(EndgameService service, EndgameProperties properties) {
        this.service = service;
        this.properties = properties;
    }

    @GetMapping("/api/games/{game}/endgame")
    public EndgameSchedule schedule(@PathVariable("game") String game) {
        if (!EndgameService.GAME.equals(game)) {
            throw new UserFacingException(HttpStatus.NOT_FOUND, "고난이도 콘텐츠 일정을 지원하지 않는 게임이에요.");
        }
        if (!properties.enabled()) {
            throw new UserFacingException(HttpStatus.SERVICE_UNAVAILABLE, "지금은 고난이도 콘텐츠 일정을 볼 수 없어요.");
        }
        return service.schedule();
    }
}
