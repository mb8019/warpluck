package io.github.mb8019.warpluck.gacha;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;

import io.github.mb8019.warpluck.config.Josa;
import io.github.mb8019.warpluck.config.UserFacingException;
import io.github.mb8019.warpluck.game.Game;

/**
 * 유저가 붙여넣은 뽑기 기록 API URL (원신 기원 / 스타레일 워프 / 젠레스 신호 탐색).
 *
 * <p>API 주소와 파라미터는 서버(글로벌/중국)와 게임 버전마다 달라서 하드코딩하지 않는다.
 * 붙여넣은 URL을 그대로 쓰고 페이지 관련 파라미터만 바꾼다. 대신 호스트는 화이트리스트로 검사한다
 * (서버가 대신 요청을 보내므로 임의 주소를 허용하면 SSRF가 된다).
 */
public final class GachaUrl {

    private static final Pattern URL_IN_TEXT = Pattern.compile("https://[^\\s\"'<>]+");
    /** 페이지마다 바꾸는 파라미터. 배너 선택 파라미터 이름은 게임마다 달라서 둘 다 지운다 */
    private static final Set<String> PAGING_PARAMS = Set.of("gacha_type", "real_gacha_type", "page", "size", "end_id", "lang");

    private final URI base;

    private GachaUrl(URI base) {
        this.base = base;
    }

    public static GachaUrl parse(String raw, Game game, List<String> allowedHostSuffixes) {
        if (raw == null || raw.isBlank()) {
            throw invalid("기록 URL을 붙여넣어 주세요.");
        }
        // 스크립트 출력을 통째로 붙여넣어도 URL 부분만 쓴다
        Matcher matcher = URL_IN_TEXT.matcher(raw.strip());
        if (!matcher.find()) {
            throw invalid("https:// 로 시작하는 URL을 찾지 못했어요.");
        }
        URI uri;
        try {
            uri = new URI(matcher.group());
        } catch (URISyntaxException e) {
            throw invalid("URL 형식이 올바르지 않아요.");
        }
        String host = uri.getHost();
        if (host == null || allowedHostSuffixes.stream().noneMatch(suffix -> matchesHost(host, suffix))) {
            throw invalid("호요버스 뽑기 기록 URL이 아니에요.");
        }
        String query = uri.getRawQuery();
        if (query == null || !(query.startsWith("authkey=") || query.contains("&authkey="))) {
            throw invalid("URL에 authkey가 없어요. 복사 중에 잘리지 않았는지 확인해 주세요.");
        }
        Game urlGame = gameOf(uri).orElse(game);
        if (urlGame != game) {
            throw invalid("%s 기록 URL이에요. 위에서 %s 고른 뒤 다시 불러와 주세요.".formatted(urlGame.label(), Josa.object(urlGame.label())));
        }
        if (uri.getPath() == null || !uri.getPath().contains("getGachaLog")) {
            // 게임 안 기록 웹페이지 주소를 붙여넣은 경우: 같은 authkey로 기록 API 주소를 만든다
            if (!host.endsWith("hoyoverse.com") && !host.endsWith("mihoyo.com")) {
                throw invalid("뽑기 기록 API URL이 아니에요. 안내된 스크립트로 URL을 다시 뽑아 주세요.");
            }
            uri = URI.create(game.apiEndpoint(host.endsWith("mihoyo.com")) + "?" + query);
        }
        return new GachaUrl(uri);
    }

    /** game_biz 파라미터, 호스트, 경로 순서로 어느 게임의 URL인지 알아낸다 */
    private static Optional<Game> gameOf(URI uri) {
        for (String param : uri.getRawQuery().split("&")) {
            if (param.startsWith("game_biz=")) {
                Optional<Game> game = Game.fromGameBiz(param.substring("game_biz=".length()));
                if (game.isPresent()) {
                    return game;
                }
            }
        }
        Optional<Game> byHost = Game.fromHost(uri.getHost());
        if (byHost.isPresent()) {
            return byHost;
        }
        String path = uri.getPath() == null ? "" : uri.getPath();
        return Arrays.stream(Game.values()).filter(game -> path.contains("/" + game.keyword() + "/")).findFirst();
    }

    private static boolean matchesHost(String host, String suffix) {
        return host.equals(suffix) || host.endsWith("." + suffix);
    }

    private static UserFacingException invalid(String message) {
        return new UserFacingException(HttpStatus.BAD_REQUEST, message);
    }

    /**
     * 원래 쿼리(authkey 등)는 인코딩된 그대로 두고 배너·페이지 파라미터만 바꾼 URL.
     * 이름을 한국어로 받도록 lang도 고정한다 (원신은 item_id가 비어 있어 이름으로 상시 5성을 찾는다).
     */
    public URI page(String poolParam, String poolValue, int page, int size, String endId) {
        List<String> params = new ArrayList<>();
        for (String param : base.getRawQuery().split("&")) {
            String key = param.contains("=") ? param.substring(0, param.indexOf('=')) : param;
            if (!param.isEmpty() && !PAGING_PARAMS.contains(key)) {
                params.add(param);
            }
        }
        params.add(poolParam + "=" + poolValue);
        params.add("lang=ko-kr");
        params.add("page=" + page);
        params.add("size=" + size);
        params.add("end_id=" + endId);
        return URI.create(base.getScheme() + "://" + base.getRawAuthority() + base.getRawPath()
                + "?" + String.join("&", params));
    }
}
