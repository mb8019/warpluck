package io.github.mb8019.warpluck.codes;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import io.github.mb8019.warpluck.game.Game;
import tools.jackson.databind.JsonNode;

/**
 * 원신·스타레일·젠레스 리딤코드 목록. 커뮤니티 API 두 곳을 합친다.
 * <ul>
 *   <li>hoyo-codes: 실제 계정으로 입력해 보고 아직 쓸 수 있는 코드만 준다 (만료되면 빠진다)</li>
 *   <li>hoyoverse-api(ennead): 사용 가능·만료 코드를 나눠 주고 보상 목록이 있다</li>
 * </ul>
 * 둘 중 한 곳이라도 사용 가능이라고 하면 보여 준다. 새 코드가 한쪽에 먼저 올라오는 경우가 많아서다.
 * 목록은 refresh 간격마다 다시 받고(요청이 올 때), 두 곳 모두 실패하면 예전에 받은 목록을 그대로 보여 준다.
 */
@Component
public class RedeemCodeService {

    private static final Logger log = LoggerFactory.getLogger(RedeemCodeService.class);
    /** 코드는 영문 대문자와 숫자다. 교환 주소에 그대로 넣으니 그 밖의 값은 버린다 */
    private static final Pattern CODE = Pattern.compile("[A-Z0-9]{5,32}");
    /** 자주 나오는 보상 이름만 한국어로 바꾼다 (나머지는 받은 그대로) */
    private static final Map<Pattern, String> REWARD_NAMES = Map.of(
            Pattern.compile("(?i)\\bprimogems?\\b"), "원석",
            Pattern.compile("(?i)\\bmora\\b"), "모라",
            Pattern.compile("(?i)\\bhero'?s wit\\b"), "영웅의 경험",
            Pattern.compile("(?i)\\bstellar jades?\\b"), "성옥",
            Pattern.compile("(?i)\\bcredits?\\b"), "크레딧",
            Pattern.compile("(?i)\\bpolychromes?\\b"), "필름",
            Pattern.compile("(?i)\\bdenn(?:y|ies)\\b"), "디니");

    private final RestClient restClient;
    private final RedeemCodeProperties properties;
    private final Clock clock;
    private final Map<Game, Entry> entries = new ConcurrentHashMap<>();

    @Autowired
    public RedeemCodeService(RestClient codesRestClient, RedeemCodeProperties properties) {
        this(codesRestClient, properties, Clock.systemUTC());
    }

    RedeemCodeService(RestClient restClient, RedeemCodeProperties properties, Clock clock) {
        this.restClient = restClient;
        this.properties = properties;
        this.clock = clock;
    }

    /** 게임마다 받아 둔 목록. 한 게임은 한 번에 한 요청만 갱신한다 (가상 스레드라 synchronized 대신 락) */
    private static final class Entry {
        final ReentrantLock lock = new ReentrantLock();
        List<RedeemCodes.Code> codes = List.of();
        Instant checkedAt;
        Instant failedAt;
    }

    public static boolean supported(Game game) {
        return game.provider() == Game.Provider.HOYOVERSE;
    }

    public RedeemCodes codes(Game game) {
        if (!supported(game)) {
            return new RedeemCodes(game.slug(), false, List.of(), null, false);
        }
        Entry entry = entries.computeIfAbsent(game, key -> new Entry());
        entry.lock.lock();
        try {
            Instant now = clock.instant();
            boolean fresh = entry.checkedAt != null && now.isBefore(entry.checkedAt.plus(properties.refresh()));
            boolean waiting = entry.failedAt != null && now.isBefore(entry.failedAt.plus(properties.retryAfter()));
            if (properties.enabled() && !fresh && !waiting) {
                refresh(game, entry, now);
            }
            boolean stale = entry.checkedAt != null && entry.failedAt != null;
            return new RedeemCodes(game.slug(), true, entry.codes, entry.checkedAt, stale);
        } finally {
            entry.lock.unlock();
        }
    }

    private void refresh(Game game, Entry entry, Instant now) {
        Optional<List<Found>> verified = fetchHoyoCodes(game);
        Optional<List<Found>> listed = fetchEnnead(game);
        if (verified.isEmpty() && listed.isEmpty()) {
            entry.failedAt = now;
            return;
        }
        entry.codes = merge(game, verified.orElse(List.of()), listed.orElse(List.of()));
        entry.checkedAt = now;
        entry.failedAt = null;
        log.info("redeem codes for {}: {}", game.slug(), entry.codes.size());
    }

    /** 코드 하나와 보상 (출처마다 모양이 달라서 문자열 목록으로 맞춘다) */
    record Found(String code, List<String> rewards) {
    }

    /** 새로 들어온 코드가 위로 오게: hoyo-codes(새것 먼저로 정렬) 다음에 ennead에만 있는 코드. 보상은 목록으로 주는 ennead를 먼저 쓴다 */
    static List<RedeemCodes.Code> merge(Game game, List<Found> verified, List<Found> listed) {
        Map<String, List<String>> rewardsByCode = new LinkedHashMap<>();
        for (Found found : listed) {
            rewardsByCode.put(found.code(), found.rewards());
        }
        Map<String, List<String>> merged = new LinkedHashMap<>();
        for (Found found : verified) {
            List<String> rewards = rewardsByCode.getOrDefault(found.code(), List.of());
            merged.putIfAbsent(found.code(), rewards.isEmpty() ? found.rewards() : rewards);
        }
        for (Found found : listed) {
            merged.putIfAbsent(found.code(), found.rewards());
        }
        List<RedeemCodes.Code> codes = new ArrayList<>();
        merged.forEach((code, rewards) -> codes.add(new RedeemCodes.Code(code, rewards.stream().map(RedeemCodeService::korean).toList(),
                redeemUrl(game, code))));
        return List.copyOf(codes);
    }

    /** 공식 교환 페이지. 호요버스 계정으로 로그인하면 코드가 채워진 채로 교환할 수 있다 */
    static String redeemUrl(Game game, String code) {
        return switch (game) {
            case GENSHIN -> "https://genshin.hoyoverse.com/en/gift?code=" + code;
            case STAR_RAIL -> "https://hsr.hoyoverse.com/gift?code=" + code;
            case ZZZ -> "https://zenless.hoyoverse.com/redemption?code=" + code;
            case WUTHERING_WAVES -> throw new IllegalArgumentException("명조 코드는 게임 안에서만 교환할 수 있다");
        };
    }

    static String korean(String reward) {
        String out = reward;
        for (Map.Entry<Pattern, String> name : REWARD_NAMES.entrySet()) {
            out = name.getKey().matcher(out).replaceAll(name.getValue());
        }
        return out;
    }

    /** hoyo-codes: {"codes":[{"id":3,"code":"…","status":"OK","rewards":"Primogems x60, Mora x5000"}]} — id가 클수록 새 코드 */
    private Optional<List<Found>> fetchHoyoCodes(Game game) {
        String key = switch (game) {
            case GENSHIN -> "genshin";
            case STAR_RAIL -> "hkrpg";
            default -> "nap";
        };
        JsonNode body = get(properties.hoyoCodesUrl() + "/codes?game=" + key, "hoyo-codes", game);
        if (body == null || !body.path("codes").isArray()) {
            return Optional.empty();
        }
        List<JsonNode> items = new ArrayList<>();
        body.path("codes").forEach(items::add);
        items.sort((a, b) -> Long.compare(b.path("id").asLong(0), a.path("id").asLong(0)));
        List<Found> found = new ArrayList<>();
        for (JsonNode item : items) {
            if (!"OK".equals(item.path("status").asString("OK"))) {
                continue;
            }
            code(item.path("code").asString("")).ifPresent(code -> found.add(new Found(code, splitRewards(item.path("rewards").asString("")))));
        }
        return Optional.of(found);
    }

    /** hoyoverse-api: {"active":[{"code":"…","rewards":["Primogems x60"]}],"inactive":[…]} — 사용 가능한 것만 쓴다 */
    private Optional<List<Found>> fetchEnnead(Game game) {
        String key = switch (game) {
            case GENSHIN -> "genshin";
            case STAR_RAIL -> "starrail";
            default -> "zenless";
        };
        JsonNode body = get(properties.enneadUrl() + "/mihoyo/" + key + "/codes", "hoyoverse-api", game);
        if (body == null || !body.path("active").isArray()) {
            return Optional.empty();
        }
        List<Found> found = new ArrayList<>();
        for (JsonNode item : body.path("active")) {
            List<String> rewards = new ArrayList<>();
            item.path("rewards").forEach(reward -> {
                String text = reward.asString("").strip();
                if (!text.isEmpty()) {
                    rewards.add(text);
                }
            });
            code(item.path("code").asString("")).ifPresent(code -> found.add(new Found(code, List.copyOf(rewards))));
        }
        return Optional.of(found);
    }

    private JsonNode get(String url, String source, Game game) {
        try {
            return restClient.get().uri(url).retrieve().body(JsonNode.class);
        } catch (RestClientException e) {
            log.info("{} codes unavailable for {}: {}", source, game.slug(), e.getClass().getSimpleName());
            return null;
        }
    }

    private static Optional<String> code(String raw) {
        String code = raw.strip().toUpperCase(Locale.ROOT);
        return CODE.matcher(code).matches() ? Optional.of(code) : Optional.empty();
    }

    private static List<String> splitRewards(String rewards) {
        return Arrays.stream(rewards.split("[,;\\n]")).map(String::strip).filter(text -> !text.isEmpty()).toList();
    }
}
