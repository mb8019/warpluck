package io.github.mb8019.warpluck.income;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import io.github.mb8019.warpluck.config.UserFacingException;
import io.github.mb8019.warpluck.endgame.EndgameProperties;
import io.github.mb8019.warpluck.endgame.EndgameService;

/**
 * 버전마다 모이는 뽑기 재화 (받아 둔 공지와 조사해 넣은 자료로만 답하므로 요청이 많아도 바깥에 묻지 않는다). 지금은 스타레일만.
 * 버전 기간과 고난이도 기수를 고난이도 일정과 같은 공지에서 읽어서, 그 일정을 꺼 두면 이것도 볼 수 없다
 */
@RestController
public class IncomeController {

    private final EndgameService endgame;
    private final EndgameProperties properties;
    private final IncomeTable starRail = IncomeTable.load(StarRailIncome.GAME);

    public IncomeController(EndgameService endgame, EndgameProperties properties) {
        this.endgame = endgame;
        this.properties = properties;
    }

    @GetMapping("/api/games/{game}/income")
    public IncomeReport income(@PathVariable("game") String game) {
        if (!StarRailIncome.GAME.equals(game)) {
            throw new UserFacingException(HttpStatus.NOT_FOUND, "버전 재화 계산을 지원하지 않는 게임이에요.");
        }
        if (!properties.enabled()) {
            throw new UserFacingException(HttpStatus.SERVICE_UNAVAILABLE, "지금은 버전 재화를 계산할 수 없어요.");
        }
        return StarRailIncome.report(endgame.versions(), starRail);
    }
}
