package io.github.mb8019.warpluck.silverpalace;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.mb8019.warpluck.silverpalace.SilverPalaceRewardList.Reward;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 공식 유튜브 채널의 "게시물" 탭 페이지에서 보상 글을 읽는다 (영어로 받는다: hl=en).
 * <ul>
 * <li>보상으로 보는 글: "Reactor Crystal ×300"처럼 개수가 적힌 것, "Event Rewards" 아래에 보상 이름이 적힌 것, "Code: ABC123"이 적힌 것.
 * 개수만 있고 선물·보상·우편 같은 말이 없는 글은 뺀다
 * <li>아는 아이템은 공식 한국어 공지의 이름으로 바꾸고, 모르는 것은 영어 그대로 둔다
 * <li>기한은 "Distribution Period"·"Event Duration" 같은 줄에서만 읽는다. 시간대가 없거나 "Server Time"이면 UTC+8로 본다
 * </ul>
 */
final class SilverPalacePosts {

    private static final String DATA = "var ytInitialData = ";
    private static final String DATA_END = ";</script>";
    private static final Pattern POST_ID = Pattern.compile("Ug[A-Za-z0-9_-]{6,38}");
    private static final Pattern AGO = Pattern.compile("(\\d{1,3})\\s+(second|minute|hour|day|week|month|year)s?\\s+ago");

    /** 보상을 준다는 글인지 (개수가 적혀 있어도 이런 말이 없으면 뺀다) */
    private static final Pattern GIVES = Pattern.compile("(?i)\\b(gifts?|rewards?|compensation|claim|in-game mail|redeem)\\b");
    private static final Pattern GIVEAWAY = Pattern.compile("(?i)\\b(giveaway|winners?|lucky draw|raffle)\\b");
    /** "Reactor Crystal ×300", "Ounces x 30,000". 이름은 대문자로 시작하는 말의 이어짐이다 ("Log in to claim Judgement Shot ×10"에서 앞 문장을 떼려고) */
    private static final Pattern COUNTED = Pattern.compile("(\\p{Lu}[\\p{L}'’\\-]*(?:\\s+(?:(?:of|the)\\s+){0,2}[\\p{Lu}\\d][\\p{L}\\d'’\\-]*){0,7}(?:\\s*\\([^()\\n]{1,20}\\))?)"
            + "\\s*(?:[×✕*]\\s*|\\bx\\s*)(\\d{1,3}(?:,\\d{3})+|\\d{1,9})(?!\\d|[.,]\\d|\\s*%|-\\p{L})");
    /** "Event Rewards" 한 줄이거나 "Event Rewards: …" */
    private static final Pattern EVENT_REWARDS = Pattern.compile("(?i)^event rewards?\\s*(?:$|[:：]\\s*(.*)$)");
    /** "Redeem Code: ABC123", "Codes: ABC123, DEF456", "Code 「ABC123」". 쌍점이나 묶음표가 있어야 한다 ("REDEEM CODE RELEASE"는 코드가 아니다) */
    private static final Pattern CODE = Pattern.compile("(?i:(?<!dress )\\bcodes?)\\s*(?:[:：]|(?=[「\\[\"“]))(.*)$");
    /** 코드라는 제목만 있는 줄 (코드는 그다음 줄) */
    private static final Pattern CODE_HEADING = Pattern.compile("(?i)^(?:[a-z]+ ){0,3}(?<!dress )codes?\\s*[:：]?$");
    private static final Pattern CODE_TOKEN = Pattern.compile("\\G[\\s,/·&「」\\[\\]\"“”]*(?:(?:and|or)\\s+)?((?=[0-9]*[A-Z])[A-Z0-9]{5,24})(?![A-Za-z0-9])");
    /** 기간이 적힌 줄. 앞의 것부터 찾는다 (점검 시간 같은 다른 기간이 먼저 나와도 받는 기간을 읽게) */
    private static final List<Pattern> PERIODS = List.of(
            Pattern.compile("(?i)\\b(distribution|claim|collection|redemption|availability) (period|duration|time)\\b"),
            Pattern.compile("(?i)\\bevent (period|duration|time)\\b"),
            Pattern.compile("(?i)\\b(available until|valid until|validity|valid|expires?|ends? (?:on|at))\\b"),
            Pattern.compile("(?i)^(?!.*\\b(maintenance|update|downtime|broadcast|stream)\\b).*\\b(period|duration)\\b"));
    /** "2027/01/05 10:00 – 18:00 (UTC+8)"처럼 같은 날 끝나는 시각 */
    private static final Pattern SAME_DAY_END = Pattern.compile("^\\s*(?:\\(?UTC\\s*[+-]\\d{1,2}\\)?)?\\s*[–—~-]\\s*(\\d{1,2}):(\\d{2})");
    private static final Pattern ZONE = Pattern.compile("UTC\\s*([+-]\\d{1,2})");
    /** 아이템 이름: 대문자로 시작하는 말들 ("will be sent via mail" 같은 문장을 이름으로 읽지 않게) */
    private static final Pattern NAME = Pattern.compile("[\\p{Lu}\\d][\\p{L}\\d'’\\-]*(?::?\\s+(?:(?:of|the|in|for|to)|\\(?[\\p{Lu}\\d][\\p{L}\\d'’\\-]*\\)?)){0,8}");
    private static final Pattern DATE = Pattern.compile(
            "(\\d{4})[/.-](\\d{1,2})[/.-](\\d{1,2})(?:,?\\s+(\\d{1,2}):(\\d{2})(?::(\\d{2}))?)?(?:\\s*\\(?UTC\\s*([+-]\\d{1,2})\\)?)?");
    private static final Pattern BULLET = Pattern.compile("^[\\s◆◇■□●○▪•·※▼▶\\-–*]+");
    private static final int MAX_TITLE = 120;
    private static final int MAX_ITEMS = 8;

    /** 영어 이름 → 공식 한국어 공지의 이름 (같은 공지의 두 언어 글을 견줘 옮겼다) */
    private static final Map<String, String> NAMES = Map.ofEntries(
            Map.entry("reactor crystal", "리액터 결정"),
            Map.entry("judgement shot", "판별 탄환"),
            Map.entry("deduction shot", "추리 탄환"),
            Map.entry("simulation shot", "재연의 탄환"),
            Map.entry("stabiliser", "안정제"),
            Map.entry("ounce", "온스"),
            Map.entry("gold bookmark of simulation", "재연의 도금 책갈피"),
            Map.entry("the science of all things volume iii", "<만물 연구> 확장편"),
            Map.entry("assistant résumé folder (5-star)", "조수 이력서 모음집·5성"),
            Map.entry("mysteries of the unwitting (5-star)", "무심한 수수께끼 모음집·5성"));

    /**
     * 게시물 탭 한 번
     *
     * @param rewards 보상 글 (새 글부터)
     * @param shown   페이지에 보인 모든 글의 번호 (보상 글이 아닌 것도)
     */
    record Page(List<Reward> rewards, Set<String> shown) {
    }

    private SilverPalacePosts() {
    }

    /**
     * 게시물 탭 페이지의 보상 글 (페이지 순서 = 새 글부터)
     *
     * @param channel 이 채널이 쓴 글만 본다 (다른 채널의 글을 공유한 것은 뺀다)
     * @return 게시물을 하나도 찾지 못했으면(확인 페이지, 모양이 바뀜) null
     */
    static Page parse(String html, String channel, Instant now) {
        int start = html == null ? -1 : html.indexOf(DATA);
        int end = start < 0 ? -1 : html.indexOf(DATA_END, start);
        if (end < 0) {
            return null;
        }
        List<JsonNode> posts;
        try {
            posts = JsonMapper.shared().readTree(html.substring(start + DATA.length(), end)).findValues("backstagePostRenderer");
        } catch (JacksonException e) {
            return null;
        }
        if (posts.isEmpty()) {
            return null;
        }
        Map<String, Reward> out = new LinkedHashMap<>();
        Set<String> shown = new LinkedHashSet<>();
        for (JsonNode post : posts) {
            String id = post.path("postId").asString("");
            String author = post.path("authorEndpoint").path("browseEndpoint").path("browseId").asString("");
            if (!POST_ID.matcher(id).matches() || !author.isEmpty() && !author.equals(channel)) {
                continue;
            }
            Instant postedAt = ago(text(post.path("publishedTimeText")), now);
            shown.add(id);
            Reward reward = read(id, text(post.path("contentText")), postedAt);
            if (reward != null) {
                out.putIfAbsent(id, reward);
            }
        }
        return new Page(List.copyOf(out.values()), shown);
    }

    private static String text(JsonNode node) {
        StringBuilder out = new StringBuilder(node.path("simpleText").asString(""));
        node.path("runs").forEach(run -> out.append(run.path("text").asString("")));
        return out.toString();
    }

    /** "1 day ago (edited)" → 어림한 때. 읽지 못하면 null */
    static Instant ago(String text, Instant now) {
        Matcher matcher = AGO.matcher(text);
        if (!matcher.find()) {
            return null;
        }
        long count = Long.parseLong(matcher.group(1));
        return now.minus(switch (matcher.group(2)) {
            case "second" -> Duration.ofSeconds(count);
            case "minute" -> Duration.ofMinutes(count);
            case "hour" -> Duration.ofHours(count);
            case "day" -> Duration.ofDays(count);
            case "week" -> Duration.ofDays(count * 7);
            case "month" -> Duration.ofDays(count * 30);
            default -> Duration.ofDays(count * 365);
        });
    }

    /** 글 하나에서 보상을 읽는다. 보상 글이 아니면 null */
    static Reward read(String id, String text, Instant postedAt) {
        List<String> lines = text.lines().map(line -> BULLET.matcher(line).replaceFirst("").strip()).filter(line -> !line.isEmpty()).toList();
        if (lines.isEmpty()) {
            return null;
        }
        Set<String> items = new LinkedHashSet<>();
        Set<String> codes = new LinkedHashSet<>();
        boolean event = false;
        boolean gives = GIVES.matcher(text).find();
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            Matcher code = CODE.matcher(line);
            if (code.find()) {
                codes(code.group(1), codes);
            }
            if (CODE_HEADING.matcher(line).matches() && i + 1 < lines.size()) {
                codes(lines.get(i + 1), codes);
            }
            Matcher heading = EVENT_REWARDS.matcher(line);
            if (heading.matches()) {
                event = true;
                String list = heading.group(1) != null && !heading.group(1).isBlank() ? heading.group(1) : i + 1 < lines.size() ? lines.get(i + 1) : "";
                if (!COUNTED.matcher(list).find()) {
                    names(list, items);
                }
            }
            if (!gives) {
                continue;
            }
            // 이름 속의 쌍점은 개수를 읽을 때 이름을 끊는다
            Matcher counted = COUNTED.matcher(line.replace("Things: Volume", "Things Volume"));
            while (counted.find()) {
                items.add(korean(counted.group(1)) + " ×" + counted.group(2));
            }
            // 개수 없이 이름만 한 줄로 적힌 것 (아는 이름만)
            String known = NAMES.get(line.toLowerCase(Locale.ROOT));
            if (known != null) {
                items.add(known);
            }
        }
        if (items.isEmpty() && codes.isEmpty()) {
            return null;
        }
        Instant[] period = period(lines);
        String kind = !codes.isEmpty() ? "code" : GIVEAWAY.matcher(text).find() ? "giveaway" : event ? "event" : "mail";
        return new Reward(id, kind, title(lines), items.stream().limit(MAX_ITEMS).toList(), codes.stream().limit(MAX_ITEMS).toList(), postedAt,
                period[0], period[1], "https://www.youtube.com/post/" + id);
    }

    private static void codes(String text, Set<String> codes) {
        Matcher token = CODE_TOKEN.matcher(text);
        while (token.find()) {
            codes.add(token.group(1));
        }
    }

    /** "Reactor Crystals, Ounces, and …" */
    private static void names(String list, Set<String> items) {
        for (String part : list.split(",\\s*(?:and\\s+)?|\\s+and\\s+")) {
            String name = part.strip().replaceAll("\\.$", "");
            if (name.length() <= 60 && NAME.matcher(name).matches()) {
                items.add(korean(name));
            }
        }
    }

    private static String korean(String raw) {
        String name = raw.strip();
        String key = name.replace(":", "").toLowerCase(Locale.ROOT);
        for (String form : List.of(key, key.replaceAll("s$", ""))) {
            for (Map.Entry<String, String> known : NAMES.entrySet()) {
                // "Claim Reactor Crystal"처럼 앞에 다른 말이 붙어도 아는 이름이면 그 이름만
                if (form.equals(known.getKey()) || form.endsWith(" " + known.getKey())) {
                    return known.getValue();
                }
            }
        }
        return name;
    }

    /** 첫 줄. 인사("Dear Detective,")로 시작하는 글은 그다음 줄의 첫 문장 */
    private static String title(List<String> lines) {
        String title = lines.get(0);
        if (title.matches("(?i)(dear|hello|greetings|hi)\\b.*") && lines.size() > 1) {
            title = lines.get(1).split("(?<=[.!?])\\s", 2)[0];
        }
        return title.length() > MAX_TITLE ? title.substring(0, MAX_TITLE) + "…" : title;
    }

    /** {시작, 끝}. 기간이 적힌 줄(과 제목뿐이면 그다음 두 줄)의 날짜. 없으면 null */
    private static Instant[] period(List<String> lines) {
        for (Pattern label : PERIODS) {
            for (int i = 0; i < lines.size(); i++) {
                if (!label.matcher(lines.get(i)).find()) {
                    continue;
                }
                for (int j = i; j < Math.min(lines.size(), i + 3); j++) {
                    Instant[] range = range(lines.get(j));
                    if (range != null) {
                        return range;
                    }
                }
            }
        }
        return new Instant[] {null, null};
    }

    /** 한 줄의 기간. 날짜가 없으면 null */
    private static Instant[] range(String line) {
        Matcher zoned = ZONE.matcher(line);
        // 시간대가 한 번만 적혀 있으면 두 날짜에 같이 쓴다
        int zone = zoned.find() ? Integer.parseInt(zoned.group(1)) : 8;
        Matcher date = DATE.matcher(line);
        Instant first = null;
        Instant last = null;
        int found = 0;
        String before = "";
        String after = "";
        LocalDate day = null;
        while (date.find()) {
            Instant at = instant(date, found > 0, zone);
            if (at == null) {
                continue;
            }
            if (found++ == 0) {
                first = at;
                before = line.substring(0, date.start());
                after = line.substring(date.end());
                day = LocalDate.of(Integer.parseInt(date.group(1)), Integer.parseInt(date.group(2)), Integer.parseInt(date.group(3)));
                last = instant(date, true, zone);
            } else {
                last = at;
            }
        }
        if (found == 0) {
            return null;
        }
        if (found > 1) {
            return last.isAfter(first) ? new Instant[] {first, last} : new Instant[] {null, null};
        }
        Matcher sameDay = SAME_DAY_END.matcher(after);
        if (sameDay.find()) {
            try {
                Instant end = day.atTime(Integer.parseInt(sameDay.group(1)), Integer.parseInt(sameDay.group(2))).toInstant(ZoneOffset.ofHours(zone));
                if (end.isAfter(first)) {
                    return new Instant[] {first, end};
                }
            } catch (DateTimeException e) {
                // 시각이 아니면 시작만 안다
            }
        }
        boolean ends = before.matches("(?i).*\\b(until|before|by|expires?|ends?)\\b.*") || before.matches(".*[–~]\\s*$");
        return ends ? new Instant[] {null, last} : new Instant[] {first, null};
    }

    /**
     * @param end  끝나는 날인지 (시각이 없으면 그날이 끝나는 때로 본다)
     * @param zone 날짜에 시간대가 붙어 있지 않을 때 (UTC+zone)
     */
    private static Instant instant(Matcher date, boolean end, int zone) {
        try {
            LocalDate day = LocalDate.of(Integer.parseInt(date.group(1)), Integer.parseInt(date.group(2)), Integer.parseInt(date.group(3)));
            LocalDateTime at = date.group(4) == null ? (end ? day.plusDays(1) : day).atStartOfDay()
                    : day.atTime(LocalTime.of(Integer.parseInt(date.group(4)), Integer.parseInt(date.group(5)),
                            date.group(6) == null ? 0 : Integer.parseInt(date.group(6))));
            return at.toInstant(ZoneOffset.ofHours(date.group(7) == null ? zone : Integer.parseInt(date.group(7))));
        } catch (DateTimeException e) {
            return null;
        }
    }
}
