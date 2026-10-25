package io.github.mb8019.warpluck.gacha;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;

import io.github.mb8019.warpluck.config.Josa;
import io.github.mb8019.warpluck.config.UserFacingException;
import io.github.mb8019.warpluck.game.Game;

/**
 * 유저가 붙여넣은 뽑기 기록 API URL (원신 기원 / 스타레일 워프 / 젠레스 변조).
 *
 * <p>API 주소와 파라미터는 서버(글로벌/중국)와 게임 버전마다 달라서 하드코딩하지 않는다.
 * 붙여넣은 URL을 그대로 쓰고 페이지 관련 파라미터만 바꾼다. 대신 호스트는 화이트리스트로 검사한다
 * (서버가 대신 요청을 보내므로 임의 주소를 허용하면 SSRF가 된다).
 */
public final class GachaUrl implements GachaLink {

    /** URL에 쓸 수 있는 문자(RFC 3986)만 이어 붙인다. 한글·전각 공백·백틱 같은 글자가 붙어 있어도 URL에 섞이지 않는다 */
    private static final Pattern URL_IN_TEXT =
            Pattern.compile("https://[A-Za-z0-9\\-._~:/?#\\[\\]@!$&()*+,;=%]+", Pattern.CASE_INSENSITIVE);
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
        // 스크립트 출력이나 다른 주소와 함께 붙여넣어도 URL 부분만 골라 쓴다
        List<String> candidates = new ArrayList<>();
        Matcher matcher = URL_IN_TEXT.matcher(raw.strip());
        while (matcher.find()) {
            candidates.add(trimTrailingPunctuation(matcher.group()));
        }
        if (candidates.isEmpty()) {
            throw invalid("https:// 로 시작하는 URL을 찾지 못했어요.");
        }
        // 호요버스 주소, 그중에서도 기록 API 주소를 먼저 시도하고, 다 안 되면 가장 그럴듯한 주소의 오류를 알려 준다
        candidates.sort(Comparator.comparingInt((String candidate) -> priority(candidate, allowedHostSuffixes)));
        UserFacingException first = null;
        for (String candidate : candidates) {
            try {
                return parseOne(candidate, game, allowedHostSuffixes);
            } catch (UserFacingException e) {
                if (first == null) {
                    first = e;
                }
            }
        }
        throw first;
    }

    private static GachaUrl parseOne(String text, Game game, List<String> allowedHostSuffixes) {
        URI uri;
        try {
            uri = new URI(text);
        } catch (URISyntaxException e) {
            throw invalid("URL 형식이 올바르지 않아요.");
        }
        String host = hostOf(uri);
        if (host == null || allowedHostSuffixes.stream().noneMatch(suffix -> matchesHost(host, suffix))) {
            throw invalid("호요버스 뽑기 기록 URL이 아니에요.");
        }
        // 기록 API는 기본 포트(443)만 쓴다. 다른 포트는 허용한 호스트의 내부 서비스를 두드리는 데 쓰일 수 있다
        // (localhost는 테스트용 가짜 서버에만 쓰는 설정이라 예외로 둔다)
        boolean validPort = uri.getPort() == -1 || uri.getPort() >= 1 && uri.getPort() <= 65_535;
        if (!validPort || uri.getPort() != -1 && uri.getPort() != 443 && !host.equals("localhost")) {
            throw invalid("URL 형식이 올바르지 않아요.");
        }
        String query = uri.getRawQuery();
        if (query == null || !hasAuthkey(query)) {
            throw invalid("URL에 authkey가 없어요. 복사 중에 잘리지 않았는지 확인해 주세요.");
        }
        Game urlGame = gameOf(uri, host).orElse(game);
        if (urlGame != game) {
            throw invalid("%s 기록 URL이에요. 위에서 %s 고른 뒤 다시 불러와 주세요.".formatted(urlGame.label(), Josa.object(urlGame.label())));
        }
        if (uri.getPath() == null || !uri.getPath().contains("getGachaLog")) {
            // 게임 안 기록 웹페이지 주소를 붙여넣은 경우: 같은 authkey로 기록 API 주소를 만든다
            if (!host.endsWith("hoyoverse.com") && !host.endsWith("mihoyo.com")) {
                throw invalid("뽑기 기록 API URL이 아니에요. 안내된 스크립트로 URL을 다시 뽑아 주세요.");
            }
            return new GachaUrl(URI.create(game.apiEndpoint(isChina(query, host)) + "?" + query));
        }
        // 대소문자를 맞추고 사용자 정보(user@)는 버린 주소로 요청한다. 경로와 쿼리는 받은 그대로(인코딩 포함) 쓴다
        String port = uri.getPort() == -1 ? "" : ":" + uri.getPort();
        return new GachaUrl(URI.create("https://" + host + port + uri.getRawPath() + "?" + query));
    }

    private static int priority(String candidate, List<String> allowedHostSuffixes) {
        try {
            String host = hostOf(new URI(candidate));
            boolean allowed = host != null && allowedHostSuffixes.stream().anyMatch(suffix -> matchesHost(host, suffix));
            if (!allowed) {
                return 2;
            }
            return candidate.contains("getGachaLog") ? 0 : 1;
        } catch (URISyntaxException e) {
            return 3;
        }
    }

    private static String hostOf(URI uri) {
        return uri.getHost() == null ? null : uri.getHost().toLowerCase(Locale.ROOT);
    }

    /** 문장 끝에 붙은 마침표·쉼표나 괄호로 감싼 URL의 닫는 괄호는 URL이 아니다 */
    private static String trimTrailingPunctuation(String url) {
        String trimmed = url;
        while (!trimmed.isEmpty()) {
            char last = trimmed.charAt(trimmed.length() - 1);
            boolean unmatchedParen = last == ')' && trimmed.chars().filter(c -> c == '(').count() < trimmed.chars().filter(c -> c == ')').count();
            if (last == '.' || last == ',' || unmatchedParen) {
                trimmed = trimmed.substring(0, trimmed.length() - 1);
            } else {
                break;
            }
        }
        return trimmed;
    }

    /** authkey 값이 비어 있으면 호요버스가 인증 오류를 줄 뿐이라 미리 막는다 */
    private static boolean hasAuthkey(String rawQuery) {
        return Arrays.stream(rawQuery.split("&")).anyMatch(param -> param.startsWith("authkey=") && param.length() > "authkey=".length());
    }

    private static Optional<String> gameBiz(String rawQuery) {
        return Arrays.stream(rawQuery.split("&"))
                .filter(param -> param.startsWith("game_biz="))
                .map(param -> param.substring("game_biz=".length()).toLowerCase(Locale.ROOT))
                .findFirst();
    }

    /** 중국 서버 여부는 game_biz(…_cn)로 판단하고, 없으면 호스트(mihoyo.com)로 판단한다 */
    private static boolean isChina(String rawQuery, String host) {
        return gameBiz(rawQuery).map(biz -> biz.endsWith("_cn")).orElse(host.endsWith("mihoyo.com"));
    }

    /** game_biz 파라미터, 호스트, 경로 순서로 어느 게임의 URL인지 알아낸다 */
    private static Optional<Game> gameOf(URI uri, String host) {
        Optional<Game> byBiz = gameBiz(uri.getRawQuery()).flatMap(Game::fromGameBiz);
        if (byBiz.isPresent()) {
            return byBiz;
        }
        Optional<Game> byHost = Game.fromHost(host);
        if (byHost.isPresent()) {
            return byHost;
        }
        String path = uri.getPath() == null ? "" : uri.getPath().toLowerCase(Locale.ROOT);
        // 원신 글로벌 웹페이지는 /hk4e/ 대신 /genshin/ 경로를 쓴다
        if (path.contains("/genshin/")) {
            return Optional.of(Game.GENSHIN);
        }
        return Arrays.stream(Game.values()).filter(candidate -> path.contains("/" + candidate.keyword() + "/")).findFirst();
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
     * 쪽 번호(page)는 보내지 않고 end_id로만 넘긴다: page는 더 이상 쓰이지 않는 값이고(다른 기록 도구들도 보내지 않는다),
     * end_id와 같이 보내면 서버가 어느 쪽을 따를지 보장되지 않는다 (젠레스가 배너마다 5개에서 멈춘 일이 있었다)
     */
    public URI page(String poolParam, String poolValue, int size, String endId) {
        List<String> params = new ArrayList<>();
        for (String param : base.getRawQuery().split("&")) {
            String key = param.contains("=") ? param.substring(0, param.indexOf('=')) : param;
            if (!param.isEmpty() && !PAGING_PARAMS.contains(key)) {
                params.add(param);
            }
        }
        params.add(poolParam + "=" + poolValue);
        params.add("lang=ko-kr");
        params.add("size=" + size);
        params.add("end_id=" + endId);
        return URI.create(base.getScheme() + "://" + base.getRawAuthority() + base.getRawPath()
                + "?" + String.join("&", params));
    }
}
