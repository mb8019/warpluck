package io.github.mb8019.warpluck.income;

import java.time.Instant;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import io.github.mb8019.warpluck.config.UserFacingException;
import io.github.mb8019.warpluck.endgame.EndgameProperties;
import io.github.mb8019.warpluck.endgame.EndgameService;

/**
 * 버전마다 모이는 뽑기 재화 (받아 둔 공지와 조사해 넣은 자료로만 답하므로 요청이 많아도 바깥에 묻지 않는다). 스타레일과 명조.
 * 스타레일은 버전 기간과 고난이도 기수를 고난이도 일정과 같은 공지에서 읽어서, 그 일정을 꺼 두면 이것도 볼 수 없다.
 * 명조는 공식 사이트 공지를 따로 읽는다 ({@link WuwaNoticeService})
 */
@RestController
public class IncomeController {

    private final EndgameService endgame;
    private final EndgameProperties properties;
    private final WuwaNoticeService wuwaNotices;
    private final WuwaIncomeProperties wuwaProperties;
    private final IncomeTable starRail = IncomeTable.load(StarRailIncome.GAME);
    private final GenshinNoticeService genshinNotices;
    private final HoyoIncomeProperties hoyoProperties;
    private final IncomeTable wuwa = IncomeTable.load(WuwaIncome.GAME);
    private final IncomeTable genshin = IncomeTable.load(GenshinIncome.GAME);
    private final ZzzNoticeService zzzNotices;
    private final IncomeTable zzz = IncomeTable.load(ZzzIncome.GAME);
    private final IncomeTable silverPalace = IncomeTable.load(SilverPalaceIncome.GAME);

    public IncomeController(EndgameService endgame, EndgameProperties properties, WuwaNoticeService wuwaNotices, WuwaIncomeProperties wuwaProperties,
            GenshinNoticeService genshinNotices, ZzzNoticeService zzzNotices, HoyoIncomeProperties hoyoProperties) {
        this.zzzNotices = zzzNotices;
        this.endgame = endgame;
        this.properties = properties;
        this.wuwaNotices = wuwaNotices;
        this.wuwaProperties = wuwaProperties;
        this.genshinNotices = genshinNotices;
        this.hoyoProperties = hoyoProperties;
    }

    @GetMapping("/api/games/{game}/income")
    public IncomeReport income(@PathVariable("game") String game) {
        if (WuwaIncome.GAME.equals(game)) {
            if (!wuwaProperties.enabled()) {
                throw new UserFacingException(HttpStatus.SERVICE_UNAVAILABLE, "지금은 버전 재화를 계산할 수 없어요.");
            }
            return WuwaIncome.report(wuwaNotices.versions(), wuwa, Instant.now());
        }
        if (GenshinIncome.GAME.equals(game)) {
            if (!hoyoProperties.genshinEnabled()) {
                throw new UserFacingException(HttpStatus.SERVICE_UNAVAILABLE, "지금은 버전 재화를 계산할 수 없어요.");
            }
            return GenshinIncome.report(genshinNotices.versions(), genshin, Instant.now());
        }
        if (ZzzIncome.GAME.equals(game)) {
            if (!hoyoProperties.zzzEnabled()) {
                throw new UserFacingException(HttpStatus.SERVICE_UNAVAILABLE, "지금은 버전 재화를 계산할 수 없어요.");
            }
            return ZzzIncome.report(zzzNotices.versions(), zzz, Instant.now());
        }
        if (SilverPalaceIncome.GAME.equals(game)) {
            // 공지에서 옮겨 적은 것만 답한다 (바깥에 묻지 않아서 끄는 값이 없다)
            return SilverPalaceIncome.report(silverPalace);
        }
        if (!StarRailIncome.GAME.equals(game)) {
            throw new UserFacingException(HttpStatus.NOT_FOUND, "버전 재화 계산을 지원하지 않는 게임이에요.");
        }
        if (!properties.enabled()) {
            throw new UserFacingException(HttpStatus.SERVICE_UNAVAILABLE, "지금은 버전 재화를 계산할 수 없어요.");
        }
        return StarRailIncome.report(endgame.versions(), starRail);
    }
}
