package io.github.mb8019.warpluck.gacha;

import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;

import io.github.mb8019.warpluck.config.UserFacingException;

/**
 * 명조 튜닝 기록 링크. 게임에서 튜닝 기록을 열면 로그(Client.log)에 이런 주소가 남는다:
 * {@code https://aki-gm-resources-oversea.aki-game.net/aki/gacha/index.html#/record?svr_id=…&player_id=…&record_id=…&resources_id=…}.
 *
 * <p>이 주소로는 요청하지 않고 값만 꺼내서 정해진 기록 API로 보낸다 (그래서 임의 주소로 요청이 가지 않는다).
 * record_id는 기록을 조회할 수 있는 인증 값이라 저장하거나 로그에 남기지 않는다.
 *
 * @param china      중국 서버 링크인지 (기록 API 주소가 다르다)
 * @param playerId   UID
 * @param serverId   서버 ID
 * @param recordId   기록 조회 인증 값
 * @param cardPoolId 링크의 resources_id (기록 API가 함께 요구한다)
 * @param language   기록 이름의 언어 (링크에 있는 게임 언어, 없으면 한국어)
 */
public record KuroLink(boolean china, String playerId, String serverId, String recordId, String cardPoolId, String language)
        implements GachaLink {

    /** URL에 쓸 수 있는 문자(RFC 3986)만 이어 붙인다 */
    private static final Pattern URL_IN_TEXT =
            Pattern.compile("https://[A-Za-z0-9\\-._~:/?#\\[\\]@!$&()*+,;=%]+", Pattern.CASE_INSENSITIVE);
    private static final List<String> HOSTS = List.of("aki-game.com", "aki-game.net");
    private static final Pattern UID = Pattern.compile("\\d{6,12}");
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_-]{1,128}");
    private static final Pattern LANGUAGE = Pattern.compile("[A-Za-z-]{2,16}");

    /** 붙여넣은 글에 명조 튜닝 기록 링크가 있는지 (다른 게임을 고른 채 붙여넣었을 때 알려 주려고) */
    public static boolean present(String raw) {
        return raw != null && candidates(raw).stream().anyMatch(candidate -> hostOf(candidate) != null && allowed(hostOf(candidate)));
    }

    public static KuroLink parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw invalid("튜닝 기록 링크를 붙여넣어 주세요.");
        }
        List<String> candidates = candidates(raw);
        if (candidates.isEmpty()) {
            throw invalid("https:// 로 시작하는 링크를 찾지 못했어요.");
        }
        // 스크립트 출력이나 다른 주소와 함께 붙여넣어도 명조 링크를 먼저 시도한다
        candidates.sort((a, b) -> Boolean.compare(!isKuro(a), !isKuro(b)));
        UserFacingException first = null;
        for (String candidate : candidates) {
            try {
                return parseOne(candidate);
            } catch (UserFacingException e) {
                if (first == null) {
                    first = e;
                }
            }
        }
        throw first;
    }

    private static KuroLink parseOne(String text) {
        URI uri;
        try {
            uri = new URI(text);
        } catch (URISyntaxException e) {
            throw invalid("링크 형식이 올바르지 않아요.");
        }
        String host = uri.getHost() == null ? null : uri.getHost().toLowerCase(Locale.ROOT);
        if (host == null || !allowed(host)) {
            throw invalid("명조 튜닝 기록 링크가 아니에요.");
        }
        // 값은 주소의 #/record? 뒤에 있다. 혹시 일반 쿼리로 오는 경우도 같이 본다
        Map<String, String> params = new HashMap<>();
        readParams(uri.getRawQuery(), params);
        String fragment = uri.getRawFragment();
        if (fragment != null && fragment.contains("?")) {
            readParams(fragment.substring(fragment.indexOf('?') + 1), params);
        }
        String playerId = params.getOrDefault("player_id", "");
        if (!UID.matcher(playerId).matches()) {
            throw invalid("링크에 UID(player_id)가 없어요. 복사 중에 잘리지 않았는지 확인해 주세요.");
        }
        String recordId = params.getOrDefault("record_id", "");
        String serverId = params.getOrDefault("svr_id", "");
        String cardPoolId = params.getOrDefault("resources_id", "");
        if (!TOKEN.matcher(recordId).matches() || !TOKEN.matcher(serverId).matches() || !TOKEN.matcher(cardPoolId).matches()) {
            throw invalid("링크에 기록 조회 정보가 빠져 있어요. 복사 중에 잘리지 않았는지 확인해 주세요.");
        }
        String language = params.getOrDefault("lang", "");
        if (!LANGUAGE.matcher(language).matches()) {
            language = "ko";
        }
        // 글로벌 서버 링크는 -oversea 호스트이거나 svr_area=global이다
        String area = params.getOrDefault("svr_area", "").toLowerCase(Locale.ROOT);
        boolean global = host.contains("-oversea") || area.equals("global") || !area.equals("cn") && host.endsWith(".net");
        return new KuroLink(!global, playerId, serverId, recordId, cardPoolId, language);
    }

    private static List<String> candidates(String raw) {
        List<String> found = new ArrayList<>();
        Matcher matcher = URL_IN_TEXT.matcher(raw.strip());
        while (matcher.find()) {
            String url = matcher.group();
            // 문장 끝 마침표·쉼표는 링크가 아니다
            while (url.endsWith(".") || url.endsWith(",")) {
                url = url.substring(0, url.length() - 1);
            }
            found.add(url);
        }
        return found;
    }

    private static boolean isKuro(String candidate) {
        String host = hostOf(candidate);
        return host != null && allowed(host);
    }

    private static String hostOf(String candidate) {
        try {
            String host = new URI(candidate).getHost();
            return host == null ? null : host.toLowerCase(Locale.ROOT);
        } catch (URISyntaxException e) {
            return null;
        }
    }

    private static boolean allowed(String host) {
        return HOSTS.stream().anyMatch(suffix -> host.equals(suffix) || host.endsWith("." + suffix));
    }

    private static void readParams(String raw, Map<String, String> out) {
        if (raw == null) {
            return;
        }
        for (String pair : raw.split("&")) {
            int eq = pair.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            try {
                out.putIfAbsent(pair.substring(0, eq), URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
            } catch (IllegalArgumentException e) {
                // 잘못 인코딩된 값은 없는 것으로 본다
            }
        }
    }

    private static UserFacingException invalid(String message) {
        return new UserFacingException(HttpStatus.BAD_REQUEST, message);
    }

    /** 실수로 로그에 찍혀도 인증 값은 드러나지 않게 한다 */
    @Override
    public String toString() {
        return "KuroLink[china=%s, playerId=%s, serverId=%s]".formatted(china, playerId, serverId);
    }
}
