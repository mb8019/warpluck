package io.github.mb8019.warpluck.maplestory;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;

/**
 * 넥슨 Open API의 스타포스 강화 기록(/maplestory/v1/history/starforce) 응답을 읽는다 (공식 설명서의 모양 기준).
 * {count, next_cursor, starforce_history: [{item_upgrade_result, before_starforce_count, after_starforce_count, starcatch_result,
 * superior_item_flag, destroy_defence, chance_time, event_field_flag, upgrade_item, protect_shield, target_item, date_create,
 * starforce_event_list: [{success_rate, destroy_decrease_rate, starforce_event_range, …}]}]}.
 * 설명서에는 값의 보기(어떤 말이 오는지)가 없어서, "적용"·"미적용"처럼 뜻이 분명한 말만 읽고 나머지는 unknown으로 둔다:
 * 화면은 unknown인 시도를 기댓값과 견주지 않는다 (잘못 읽어 운을 틀리게 말하지 않게)
 */
public final class NexonStarforce {

    static final int MAX_ITEM = 60;
    static final int TOP_STAR = 30;
    static final String YES = "yes";
    static final String NO = "no";
    static final String UNKNOWN = "unknown";
    private static final Pattern NEGATIVE = Pattern.compile("미적용|미사용|아님|아닙|없음|실패|일반");
    private static final Pattern POSITIVE = Pattern.compile("적용|성공|사용");
    private static final Pattern NUMBER = Pattern.compile("\\s*(\\d{1,4}(?:\\.\\d{1,4})?)\\s*%?\\s*");
    private static final Pattern STAR_LIST = Pattern.compile("\\s*\\d{1,2}(?:\\s*,\\s*\\d{1,2}){0,40}\\s*");
    private static final Pattern STAR_RANGE = Pattern.compile("\\s*(\\d{1,2})\\s*성?\\s*[~\\-]\\s*(\\d{1,2})\\s*성?\\s*");
    private static final Pattern CURSOR = Pattern.compile("[A-Za-z0-9_\\-=+/.]{1,500}");

    private NexonStarforce() {
    }

    /** 한 쪽(page)에서 읽은 것 */
    public record Page(List<StarforceHistory.Attempt> attempts, int unread, String nextCursor) {
    }

    /**
     * 응답 하나를 읽는다. 모양이 설명서와 다르면 IllegalArgumentException (빈 기록으로 보이지 않게).
     *
     * @param day 이 응답을 받은 날 (강화한 때를 읽지 못한 시도는 이날 낮으로 적는다)
     */
    public static Page page(JsonNode root, LocalDate day) {
        JsonNode list = root == null ? null : root.get("starforce_history");
        if (list == null || !list.isArray()) {
            throw new IllegalArgumentException("starforce_history is not a list");
        }
        List<StarforceHistory.Attempt> attempts = new ArrayList<>();
        int unread = 0;
        for (JsonNode node : list) {
            StarforceHistory.Attempt attempt = node != null && node.isObject() ? attempt(node, day) : null;
            if (attempt == null) {
                unread++;
            } else {
                attempts.add(attempt);
            }
        }
        JsonNode next = root.get("next_cursor");
        String cursor = next != null && next.isString() && CURSOR.matcher(next.asString()).matches() ? next.asString() : null;
        return new Page(List.copyOf(attempts), unread, cursor);
    }

    private static StarforceHistory.Attempt attempt(JsonNode node, LocalDate day) {
        Integer before = star(node.get("before_starforce_count"));
        Integer after = star(node.get("after_starforce_count"));
        if (before == null || after == null) {
            return null;
        }
        String starCatch = flag(node.get("starcatch_result"));
        String guard = flag(node.get("destroy_defence"));
        String chance = flag(node.get("chance_time"));
        String sure = chance;
        Double cut = 0.0;
        JsonNode events = node.get("starforce_event_list");
        if (events != null && events.isArray()) {
            for (JsonNode event : events) {
                if (event == null || !event.isObject()) {
                    continue;
                }
                Boolean applies = applies(event.get("starforce_event_range"), before);
                Double success = number(event.get("success_rate"));
                if (success == null || success > 0) {
                    // 100%가 이 별에 걸리면 확정, 걸리는지 모르거나 100이 아닌 값이면(뜻을 몰라) 모름
                    String here = success != null && Boolean.FALSE.equals(applies) ? NO : success != null && success >= 100 && Boolean.TRUE.equals(applies) ? YES : UNKNOWN;
                    sure = stronger(sure, here);
                }
                Double decrease = number(event.get("destroy_decrease_rate"));
                if (decrease == null || decrease > 0) {
                    if (decrease == null || applies == null || decrease > 100) {
                        cut = Boolean.FALSE.equals(applies) ? cut : null;
                    } else if (applies && cut != null) {
                        cut = Math.max(cut, decrease);
                    }
                }
            }
        } else if (events != null && !events.isNull()) {
            sure = stronger(sure, UNKNOWN);
            cut = null;
        }
        String skip = null;
        String superior = superior(node.get("superior_item_flag"));
        String shield = stronger(flag(node.get("protect_shield")), flag(node.get("event_field_flag")));
        if (YES.equals(superior)) {
            skip = "superior";
        } else if (used(node.get("upgrade_item"))) {
            skip = "scroll";
        } else if (YES.equals(shield)) {
            skip = "shield";
        } else if (UNKNOWN.equals(superior) || UNKNOWN.equals(shield)) {
            skip = UNKNOWN;
        }
        return new StarforceHistory.Attempt(when(node.get("date_create"), day), before, after, result(node.get("item_upgrade_result"), before, after),
                starCatch, guard, sure, cut, skip, name(node.get("target_item")));
    }

    /** yes가 가장 세고, 그다음 unknown */
    private static String stronger(String a, String b) {
        return YES.equals(a) || YES.equals(b) ? YES : UNKNOWN.equals(a) || UNKNOWN.equals(b) ? UNKNOWN : NO;
    }

    /** 별 수: 0~30의 정수 (글로 적힌 숫자도 받는다) */
    private static Integer star(JsonNode node) {
        if (node == null) {
            return null;
        }
        double value;
        if (node.isNumber()) {
            value = node.asDouble();
        } else if (node.isString() && node.asString().strip().matches("\\d{1,2}")) {
            value = Integer.parseInt(node.asString().strip());
        } else {
            return null;
        }
        return value >= 0 && value <= TOP_STAR && value == Math.rint(value) ? (int) value : null;
    }

    private static String text(JsonNode node) {
        return node != null && node.isString() ? node.asString().strip() : null;
    }

    /** "적용"·"성공"이면 yes, 비었거나 "미적용"·"실패"·"아님"이면 no, 그 밖의 말은 unknown */
    static String flag(JsonNode node) {
        if (node == null || node.isNull()) {
            return NO;
        }
        if (node.isBoolean()) {
            return node.asBoolean() ? YES : NO;
        }
        String text = text(node);
        if (text == null) {
            return UNKNOWN;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        if (text.isEmpty() || NEGATIVE.matcher(text).find() || lower.equals("n") || lower.equals("no") || lower.equals("false") || lower.equals("0")) {
            return NO;
        }
        if (POSITIVE.matcher(text).find() || lower.equals("y") || lower.equals("yes") || lower.equals("true") || lower.equals("1")) {
            return YES;
        }
        return UNKNOWN;
    }

    /** 슈페리얼 장비인지: "슈페리얼 장비"처럼 부정하는 말이 없으면 yes */
    private static String superior(JsonNode node) {
        String flag = flag(node);
        String text = text(node);
        return UNKNOWN.equals(flag) && text != null && text.contains("슈페리얼") ? YES : flag;
    }

    /** 주문서·강화권을 썼는지 (이름이 적혀 있으면 쓴 것) */
    private static boolean used(JsonNode node) {
        if (node == null || node.isNull()) {
            return false;
        }
        String text = text(node);
        return text == null || !(text.isEmpty() || NEGATIVE.matcher(text).find());
    }

    /** 숫자("30", "30%", 30). 비었으면 0, 읽지 못하면 null */
    private static Double number(JsonNode node) {
        if (node == null || node.isNull()) {
            return 0.0;
        }
        if (node.isNumber()) {
            double value = node.asDouble();
            return value >= 0 && value <= 10_000 ? value : null;
        }
        String text = text(node);
        if (text == null) {
            return null;
        }
        if (text.isEmpty()) {
            return 0.0;
        }
        Matcher matcher = NUMBER.matcher(text);
        return matcher.matches() ? Double.valueOf(matcher.group(1)) : null;
    }

    /** 이벤트가 이 별에서의 시도에 걸리는지 ("5,10,15" 또는 "0~21"). 읽지 못하면 null */
    private static Boolean applies(JsonNode node, int star) {
        if (node != null && node.isNumber()) {
            return node.asDouble() == star;
        }
        String text = text(node);
        if (text == null || text.isEmpty()) {
            return null;
        }
        if (STAR_LIST.matcher(text).matches()) {
            for (String part : text.split(",")) {
                if (Integer.parseInt(part.strip()) == star) {
                    return true;
                }
            }
            return false;
        }
        Matcher range = STAR_RANGE.matcher(text);
        if (range.matches()) {
            return star >= Integer.parseInt(range.group(1)) && star <= Integer.parseInt(range.group(2));
        }
        return null;
    }

    /** 결과: 글에 "파괴"가 있으면 파괴, 그 밖에는 글과 별 수로 정한다 */
    private static String result(JsonNode node, int before, int after) {
        String text = text(node);
        if (text != null && text.contains("파괴")) {
            return "destroy";
        }
        if (text != null && text.contains("실패")) {
            return after < before ? "drop" : "keep";
        }
        if (text != null && text.contains("성공")) {
            return "success";
        }
        return after > before ? "success" : after == before ? "keep" : "drop";
    }

    /** 강화한 때. 읽지 못하면 받은 날의 낮 12시(한국) */
    private static String when(JsonNode node, LocalDate day) {
        String text = text(node);
        if (text != null && text.length() <= 40) {
            try {
                return OffsetDateTime.parse(text).toInstant().toString();
            } catch (DateTimeException e) {
                // 아래에서 받은 날로 적는다
            }
        }
        return day.atTime(12, 0).toInstant(ZoneOffset.ofHours(9)).toString();
    }

    private static String name(JsonNode node) {
        String text = text(node);
        if (text == null) {
            return "";
        }
        String clean = text.replaceAll("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]", "").strip();
        return clean.length() > MAX_ITEM ? clean.substring(0, clean.offsetByCodePoints(0, Math.min(MAX_ITEM, clean.codePointCount(0, clean.length())))) : clean;
    }
}
