package io.github.mb8019.warpluck.codes;

import io.github.mb8019.warpluck.game.Game;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 리딤코드 보상 글을 "이름 ×수량"으로 다듬고, 아이템 이름을 게임 안 한국어 표기로 바꾼다.
 * <ul>
 *   <li>받는 모양이 출처마다 다르다: "Primogems x60", "60 Primogems", "Mora ×10000", "60 Stellar Jade and one fuel".
 *       수량을 읽을 수 있으면 "원석 ×60", "모라 ×10,000"으로 맞춘다. 읽지 못하면 받은 글을 그대로 둔다</li>
 *   <li>호요버스 게임의 이름은 사전(resources/reward-names/게임.tsv, tools/reward-names/build.py로 만든다)에서 찾는다.
 *       사전에 없으면 자주 나오는 재화 이름만 바꾸고 나머지는 영어로 둔다 (지어내지 않는다)</li>
 *   <li>명조는 게임의 한국어 이름표 기준으로 정해 둔 이름만 바꾼다</li>
 *   <li>"Free items"처럼 내용이 없는 글은 뺀다</li>
 * </ul>
 */
final class RewardNames {

    private static final Logger log = LoggerFactory.getLogger(RewardNames.class);

    /** "Primogems x60", "Mora ×10,000", "Astrite*100": 이름 뒤에 수량 (x는 앞에 공백이 있을 때만: 이름 끝 글자와 헷갈리지 않게) */
    private static final Pattern NAME_THEN_COUNT = Pattern.compile("^(.+?)(?:\\s+[xX]\\s*|\\s*[×*]\\s*)(\\d[\\d,]*)$");
    /** "60 Primogems", "60x Primogems": 수량 뒤에 이름 ("4-Star"처럼 숫자에 붙은 글자는 수량이 아니다) */
    private static final Pattern COUNT_THEN_NAME = Pattern.compile("^(\\d[\\d,]*)(?:\\s*[xX×]\\s*|\\s+)(\\D.*)$");
    /** "one fuel": 영어로 쓴 수량 */
    private static final Pattern WORD_THEN_NAME = Pattern.compile("(?i)^(one|two|three|four|five|six|seven|eight|nine|ten)\\s+(.+)$");
    private static final List<String> NUMBER_WORDS = List.of("one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten");
    /** "60 Stellar Jade and one fuel": 수량이 있는 것끼리 이은 글만 나눈다 (이름에 and가 들어간 아이템을 쪼개지 않게) */
    private static final Pattern JOINED = Pattern.compile("(?i)\\s+(?:and|&|\\+)\\s+");
    /** 보상을 모를 때 출처가 적어 두는 글 */
    private static final Pattern EMPTY = Pattern.compile("(?i)^(?:free\\s+(?:items?|rewards?)|unknown|none|tb[ad]|n/?a|[?\\-–—]+)$");
    private static final Pattern SPACES = Pattern.compile("\\s+");

    /** 사전에 없는 글(괄호 설명이 붙은 것 등)에서도 자주 나오는 재화 이름은 바꾼다 */
    private static final Map<Pattern, String> HOYO_COMMON = commonNames();
    /** 명조 보상 이름 (게임의 한국어 이름표 기준). 등급이 붙는 아이템은 아래 WUWA_TIERED에서 따로 바꾼다 */
    private static final Map<Pattern, String> WUWA_NAMES = Map.of(
            Pattern.compile("(?i)\\bastrites?\\b"), "별의 소리",
            Pattern.compile("(?i)\\bshell credits?\\b"), "클램 코인",
            Pattern.compile("(?i)\\blunites?\\b"), "달빛",
            Pattern.compile("(?i)\\bunion exp\\b"), "연각 경험치",
            Pattern.compile("(?i)\\blustrous tides?\\b"), "회오리의 무늬",
            Pattern.compile("(?i)\\bradiant tides?\\b"), "금빛 파도의 무늬",
            Pattern.compile("(?i)\\bforging tides?\\b"), "울린 조수의 무늬",
            Pattern.compile("(?i)\\bcrystal solvents?\\b"), "결정 용제",
            Pattern.compile("(?i)\\bpremium tuners?\\b"), "특급 튜너");
    private static final Pattern WUWA_TIERED = Pattern.compile(
            "(?i)\\b(basic|medium|advanced|premium)\\s+(resonance potion|revival inhaler|energy bag|energy core|sealed tube)s?\\b");
    private static final Map<String, String> WUWA_TIERS = Map.of("basic", "초급", "medium", "중급", "advanced", "고급", "premium", "특급");
    private static final Map<String, String> WUWA_TIERED_ITEMS = Map.of(
            "resonance potion", "공명 촉진제",
            "revival inhaler", "흡입식 소생제",
            "energy bag", "에너지 주머니",
            "energy core", "에너지 코어",
            "sealed tube", "비밀음파 통");

    private static final Map<Game, Map<String, String>> DICTIONARIES = dictionaries();

    private RewardNames() {
    }

    /** 보상 목록을 한국어로. 이어 쓴 글은 나누고, 내용이 없는 글은 뺀다 */
    static List<String> korean(Game game, List<String> rewards) {
        List<String> out = new ArrayList<>();
        for (String reward : rewards) {
            if (reward == null) {
                continue;
            }
            String text = SPACES.matcher(reward).replaceAll(" ").strip();
            if (text.isEmpty() || EMPTY.matcher(text).matches()) {
                continue;
            }
            for (String part : parts(text)) {
                out.add(one(game, part));
            }
        }
        return List.copyOf(out);
    }

    /** "A and B"는 양쪽 모두 수량이 있을 때만 나눈다 */
    private static List<String> parts(String text) {
        String[] pieces = JOINED.split(text);
        if (pieces.length < 2) {
            return List.of(text);
        }
        for (String piece : pieces) {
            if (Counted.parse(piece.strip()).count() == null) {
                return List.of(text);
            }
        }
        return List.of(pieces).stream().map(String::strip).toList();
    }

    private static String one(Game game, String text) {
        Counted counted = Counted.parse(text);
        String name = name(game, counted.name());
        return counted.count() == null ? name : name + " ×" + counted.count();
    }

    /** 아이템 이름 하나를 한국어로 (모르면 그대로) */
    private static String name(Game game, String name) {
        if (game.provider() == Game.Provider.KURO) {
            String out = WUWA_TIERED.matcher(name).replaceAll(match -> Matcher.quoteReplacement(
                    WUWA_TIERS.get(match.group(1).toLowerCase(Locale.ROOT)) + " "
                            + WUWA_TIERED_ITEMS.get(match.group(2).toLowerCase(Locale.ROOT))));
            return replaceAll(out, WUWA_NAMES);
        }
        Map<String, String> dictionary = DICTIONARIES.getOrDefault(game, Map.of());
        for (String key : keys(name)) {
            String korean = dictionary.get(key);
            if (korean != null) {
                return korean;
            }
        }
        return replaceAll(name, HOYO_COMMON);
    }

    /** 사전에서 찾아볼 이름들: 그대로, 그리고 복수형을 단수로 바꾼 것 ("Primogems", "Dennies", "Sandwiches") */
    private static List<String> keys(String name) {
        String key = key(name);
        List<String> keys = new ArrayList<>();
        keys.add(key);
        if (key.endsWith("ies")) {
            keys.add(key.substring(0, key.length() - 3) + "y");
        }
        if (key.endsWith("es")) {
            keys.add(key.substring(0, key.length() - 2));
        }
        if (key.endsWith("s")) {
            keys.add(key.substring(0, key.length() - 1));
        }
        return keys;
    }

    /** 사전 열쇠: 소문자, 굽은 따옴표는 곧은 따옴표로, 이름을 감싼 괄호·따옴표는 뗀다 */
    private static String key(String name) {
        String key = name.replace('’', '\'').replace('‘', '\'').replace('`', '\'');
        key = key.replaceAll("^[\\s\"“”「」\\[\\]]+|[\\s\"“”「」\\[\\]]+$", "");
        return SPACES.matcher(key).replaceAll(" ").toLowerCase(Locale.ROOT);
    }

    private static String replaceAll(String text, Map<Pattern, String> names) {
        String out = text;
        for (Map.Entry<Pattern, String> name : names.entrySet()) {
            out = name.getKey().matcher(out).replaceAll(Matcher.quoteReplacement(name.getValue()));
        }
        return out;
    }

    /**
     * 이름과 수량으로 나눈 보상
     *
     * @param count 천 단위 쉼표를 넣은 수량, 읽지 못했으면 null
     */
    private record Counted(String name, String count) {

        static Counted parse(String text) {
            Matcher after = NAME_THEN_COUNT.matcher(text);
            if (after.matches()) {
                return of(after.group(1), after.group(2), text);
            }
            Matcher before = COUNT_THEN_NAME.matcher(text);
            if (before.matches()) {
                return of(before.group(2), before.group(1), text);
            }
            Matcher word = WORD_THEN_NAME.matcher(text);
            if (word.matches()) {
                return new Counted(word.group(2).strip(), String.valueOf(NUMBER_WORDS.indexOf(word.group(1).toLowerCase(Locale.ROOT)) + 1));
            }
            return new Counted(text, null);
        }

        private static Counted of(String name, String digits, String text) {
            try {
                long count = Long.parseLong(digits.replace(",", ""));
                return new Counted(name.strip(), String.format(Locale.ROOT, "%,d", count));
            } catch (NumberFormatException e) {
                return new Counted(text, null);
            }
        }
    }

    /** 긴 이름을 먼저 바꾸게 순서를 지킨다 */
    private static Map<Pattern, String> commonNames() {
        Map<Pattern, String> names = new LinkedHashMap<>();
        names.put(Pattern.compile("(?i)\\bprimogems?\\b"), "원석");
        names.put(Pattern.compile("(?i)\\bmora\\b"), "모라");
        names.put(Pattern.compile("(?i)\\bhero'?s wit\\b"), "영웅의 경험");
        names.put(Pattern.compile("(?i)\\bstellar jades?\\b"), "성옥");
        names.put(Pattern.compile("(?i)\\bcredits?\\b"), "신용 포인트");
        names.put(Pattern.compile("(?i)\\bpolychromes?\\b"), "폴리크롬");
        names.put(Pattern.compile("(?i)\\bdenn(?:y|ies)\\b"), "데니");
        return names;
    }

    private static Map<Game, Map<String, String>> dictionaries() {
        Map<Game, Map<String, String>> out = new EnumMap<>(Game.class);
        for (Game game : Game.values()) {
            if (game.provider() != Game.Provider.KURO) {
                out.put(game, load(game.slug()));
            }
        }
        return out;
    }

    /** reward-names/게임.tsv: 영어 이름, 탭, 한국어 이름. 읽지 못하면 빈 사전으로 켜진다 (자주 나오는 재화만 바뀐다) */
    private static Map<String, String> load(String slug) {
        Map<String, String> names = new HashMap<>();
        String path = "reward-names/" + slug + ".tsv";
        try (InputStream in = RewardNames.class.getClassLoader().getResourceAsStream(path)) {
            if (in == null) {
                log.warn("reward names: {} is missing", path);
                return Map.of();
            }
            BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            String line;
            while ((line = reader.readLine()) != null) {
                int tab = line.indexOf('\t');
                if (tab > 0 && tab < line.length() - 1) {
                    names.putIfAbsent(key(line.substring(0, tab)), line.substring(tab + 1).strip());
                }
            }
        } catch (IOException e) {
            log.warn("reward names: {} could not be read ({})", path, e.getClass().getSimpleName());
            return Map.of();
        }
        return Map.copyOf(names);
    }
}
