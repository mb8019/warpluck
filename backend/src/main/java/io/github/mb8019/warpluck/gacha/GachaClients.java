package io.github.mb8019.warpluck.gacha;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import io.github.mb8019.warpluck.config.Josa;
import io.github.mb8019.warpluck.config.UserFacingException;
import io.github.mb8019.warpluck.game.Game;

/** 게임을 만든 회사에 맞는 방법으로 기록 링크를 읽고 기록을 받는다 (호요버스 3게임 / 명조) */
@Component
public class GachaClients {

    private final HoyoGachaClient hoyo;
    private final KuroGachaClient kuro;

    public GachaClients(HoyoGachaClient hoyo, KuroGachaClient kuro) {
        this.hoyo = hoyo;
        this.kuro = kuro;
    }

    /** 다른 회사 게임의 링크를 붙여넣었으면 어느 게임을 골라야 하는지 알려 준다 */
    public GachaLink parseUrl(Game game, String raw) {
        if (game.provider() == Game.Provider.KURO) {
            try {
                return kuro.parseUrl(raw);
            } catch (UserFacingException e) {
                throw KuroLink.present(raw) ? e : hoyoGameHint(raw).orElse(e);
            }
        }
        try {
            return hoyo.parseUrl(game, raw);
        } catch (UserFacingException e) {
            if (KuroLink.present(raw)) {
                throw mismatch(Game.WUTHERING_WAVES);
            }
            throw e;
        }
    }

    public FetchResult fetchAll(Game game, GachaLink link, FetchProgress.Listener listener, HoyoGachaClient.SavedRecords saved) {
        return switch (link) {
            case GachaUrl url -> hoyo.fetchAll(game, url, listener, saved);
            case KuroLink kuroLink -> kuro.fetchAll(game, kuroLink, listener);
        };
    }

    /** 명조를 고른 채 호요버스 기록 URL을 붙여넣었는지 */
    private Optional<UserFacingException> hoyoGameHint(String raw) {
        List<Game> matched = new ArrayList<>();
        for (Game candidate : Arrays.stream(Game.values()).filter(g -> g.provider() == Game.Provider.HOYOVERSE).toList()) {
            try {
                hoyo.parseUrl(candidate, raw);
                matched.add(candidate);
            } catch (UserFacingException e) {
                // 이 게임의 URL이 아니다
            }
        }
        if (matched.isEmpty()) {
            return Optional.empty();
        }
        if (matched.size() == 1) {
            return Optional.of(mismatch(matched.getFirst()));
        }
        return Optional.of(new UserFacingException(HttpStatus.BAD_REQUEST,
                "호요버스 게임의 기록 URL이에요. 위에서 그 게임을 고른 뒤 다시 불러와 주세요."));
    }

    private static UserFacingException mismatch(Game urlGame) {
        return new UserFacingException(HttpStatus.BAD_REQUEST, "%s 기록 URL이에요. 위에서 %s 고른 뒤 다시 불러와 주세요."
                .formatted(urlGame.label(), Josa.object(urlGame.label())));
    }
}
