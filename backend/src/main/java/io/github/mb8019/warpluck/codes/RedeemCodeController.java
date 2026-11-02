package io.github.mb8019.warpluck.codes;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import io.github.mb8019.warpluck.config.UserFacingException;
import io.github.mb8019.warpluck.game.Game;

@RestController
public class RedeemCodeController {

    private final RedeemCodeService service;

    public RedeemCodeController(RedeemCodeService service) {
        this.service = service;
    }

    /** 지금 쓸 수 있는 리딤코드. 받아 둔 목록을 주므로 자주 불러도 바깥으로 나가는 요청은 늘지 않는다 */
    @GetMapping("/api/games/{game}/codes")
    public RedeemCodes codes(@PathVariable("game") String slug) {
        Game game = Game.fromSlug(slug).orElseThrow(() -> new UserFacingException(HttpStatus.NOT_FOUND, "지원하지 않는 게임이에요."));
        return service.codesForPage(game);
    }
}
