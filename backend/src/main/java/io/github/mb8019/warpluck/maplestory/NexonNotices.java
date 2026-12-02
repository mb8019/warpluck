package io.github.mb8019.warpluck.maplestory;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.text.Normalizer;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;

/**
 * 넥슨 Open API의 메이플스토리 공지 응답을 읽는다 (공식 설명서의 모양 기준).
 * 목록: {"notice" | "update_notice" | "event_notice": [{title, url, notice_id, date, date_event_start, date_event_end}]},
 * 날짜는 "2023-12-21T00:00+09:00" 꼴. 상세: {title, url, contents(공지 본문 HTML), …}.
 * 바깥에서 온 글이라 길이를 자르고, 링크는 메이플스토리 공식 사이트의 것만 받는다
 */
public final class NexonNotices {

    static final int MAX_TITLE = 120;
    static final int MAX_BENEFITS = 12;
    static final int MAX_BENEFIT = 100;
    /** 링크가 이상하면 대신 쓰는 곳 */
    static final String SITE = "https://maplestory.nexon.com/News/Notice";
    static final String EVENT_SITE = "https://maplestory.nexon.com/News/Event";
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final Pattern OFFICIAL = Pattern.compile("https://maplestory\\.nexon\\.com/[A-Za-z0-9/_\\-?=&%.]{0,200}");
    private static final Pattern SUNDAY = Pattern.compile("^(?:\\s*[(\\[]\\s*(?:수정|추가|연장)\\s*\\d*\\s*[)\\]]\\s*){0,3}(스페셜\\s*)?썬데이\\s*메이플$");
    /** 썬데이 공지의 보이지 않는 글 (그림 위에 겹쳐 둔 것): <p class="b_srch" …>글</p> */
    private static final Pattern HIDDEN_TEXT = Pattern.compile("<p\\b[^>]{0,400}?class=\"[^\"]{0,100}?\\bb_srch\\b[^\"]{0,100}\"[^>]{0,600}>(.{0,400}?)</p>",
            Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
    private static final Pattern TAG = Pattern.compile("<[^>]{0,2000}>");
    /** 썬데이 공지가 이어 둔 가이드: title="게임정보 '스타포스 강화' 바로가기" */
    private static final Pattern GUIDE = Pattern.compile("title=\"게임정보\\s*'([^'\"<>]{1,30})'\\s*바로가기\"");
    private static final Pattern NUMERIC = Pattern.compile("&#(\\d{1,7});");
    private static final Set<String> HEADINGS = Set.of("썬데이 메이플", "스페셜 썬데이 메이플", "이벤트 기간");
    /** 앞에 붙는 꼬리표: (수정) (수정2) (연장) (추가) [점검완료] [패치완료] */
    private static final Pattern PREFIX = Pattern.compile("^(?:\\s*(?:\\(\\s*(?:수정|연장|추가)\\s*\\d*\\s*\\)|\\[\\s*(?:점검|패치)\\s*완료\\s*])\\s*)+");
    private static final Pattern DONE = Pattern.compile("\\[\\s*(?:점검|패치)\\s*완료\\s*]");
    /** 게임이 아닌 점검: 넥슨 정기점검(결제), 결제 수단, 홈페이지, 테스트월드. 점검 보상 안내도 점검이 아니다 */
    private static final Pattern NOT_GAME = Pattern.compile(
            "넥슨\\s*정기\\s*점검|결제\\s*(?:서비스|수단)?\\s*점검|홈페이지|컬쳐랜드|티머니|계좌|Npay|넥슨플레이|테스트\\s*월드|보상", Pattern.CASE_INSENSITIVE);
    private static final Pattern MAINTENANCE = Pattern.compile("점검|클라이언트\\s*패치");
    private static final Pattern PATCH = Pattern.compile("패치");
    /** 제목의 날짜: 12/10(목) */
    private static final Pattern DAY = Pattern.compile("\\d{1,2}\\s*/\\s*\\d{1,2}\\s*\\(\\s*[월화수목금토일]\\s*\\)");

    private NexonNotices() {
    }

    /** 목록의 공지 하나. 이벤트가 아니면 startsAt·endsAt은 null */
    public record Post(long id, String title, String url, Instant postedAt, Instant startsAt, Instant endsAt) {
    }

    /** 목록 응답에서 공지를 꺼낸다 (받은 순서대로). field가 배열이 아니면 IllegalArgumentException */
    public static List<Post> list(JsonNode root, String field) {
        JsonNode items = root.path(field);
        if (!items.isArray()) {
            throw new IllegalArgumentException("no " + field);
        }
        return list(root, field, SITE);
    }

    /** fallback: 공지의 주소가 공식 사이트의 것이 아닐 때 대신 쓰는 곳 */
    public static List<Post> list(JsonNode root, String field, String fallback) {
        JsonNode items = root.path(field);
        if (!items.isArray()) {
            throw new IllegalArgumentException("no " + field);
        }
        List<Post> posts = new ArrayList<>();
        Set<Long> seen = new LinkedHashSet<>();
        for (JsonNode item : items) {
            long id = id(item.path("notice_id"));
            String title = clean(item.path("title").isString() ? item.path("title").asString() : "", MAX_TITLE);
            Instant posted = time(item.path("date"));
            if (id <= 0 || title.isEmpty() || posted == null || !seen.add(id)) {
                continue;
            }
            posts.add(new Post(id, title, url(item.path("url"), fallback), posted, time(item.path("date_event_start")), time(item.path("date_event_end"))));
            if (posts.size() >= 40) {
                break;
            }
        }
        // 줄은 있는데 하나도 읽지 못했으면 모양이 달라진 것이다: 빈 목록이 아니라 받지 못한 것으로 본다
        if (posts.isEmpty() && !items.isEmpty()) {
            throw new IllegalArgumentException("no readable item in " + field);
        }
        return posts;
    }

    /** 공지 번호: 숫자, 또는 숫자로 된 글 */
    private static long id(JsonNode node) {
        if (node.isIntegralNumber()) {
            return node.asLong();
        }
        if (node.isString() && node.asString().strip().matches("\\d{1,18}")) {
            return Long.parseLong(node.asString().strip());
        }
        return -1;
    }

    /** 공식 사이트의 주소만 받는다 (다른 곳이면 공지 목록으로) */
    static String url(JsonNode node, String fallback) {
        String value = node.isString() ? node.asString().strip() : "";
        return OFFICIAL.matcher(value).matches() ? value : fallback;
    }

    static Instant time(JsonNode node) {
        if (!node.isString()) {
            return null;
        }
        String text = node.asString().strip();
        try {
            return OffsetDateTime.parse(text, DateTimeFormatter.ISO_OFFSET_DATE_TIME).toInstant();
        } catch (DateTimeException e) {
            // 시간대가 빠진 날짜는 한국 시간으로 읽는다 (설명서에는 +09:00이 붙어 있다)
            try {
                return LocalDateTime.parse(text, DateTimeFormatter.ISO_LOCAL_DATE_TIME).atZone(KST).toInstant();
            } catch (DateTimeException again) {
                return null;
            }
        }
    }

    /** 썬데이 메이플 공지인지. 스페셜이면 "special", 보통이면 "sunday", 아니면 null */
    static String sunday(String title) {
        Matcher matcher = SUNDAY.matcher(Normalizer.normalize(title, Normalizer.Form.NFKC).strip());
        return !matcher.matches() ? null : matcher.group(1) != null ? "special" : "sunday";
    }

    /**
     * 썬데이 공지 본문에서 글로 적힌 혜택 줄. 본문은 그림 한 장이고, 그 위에 겹쳐 둔 보이지 않는 글이 있을 때만 읽힌다
     * (제목·"이벤트 기간" 같은 머리글은 뺀다)
     */
    static List<String> benefits(String contents) {
        List<String> out = new ArrayList<>();
        if (contents == null) {
            return out;
        }
        // 아주 큰 본문은 앞쪽만 본다 (업데이트 안내는 800KB까지 된다. 썬데이 공지는 몇 KB)
        Matcher matcher = HIDDEN_TEXT.matcher(contents.length() > 200_000 ? contents.substring(0, 200_000) : contents);
        while (matcher.find() && out.size() < MAX_BENEFITS) {
            String line = clean(unescape(TAG.matcher(matcher.group(1)).replaceAll(" ")), MAX_BENEFIT);
            if (!line.isEmpty() && !HEADINGS.contains(line) && !out.contains(line)) {
                out.add(line);
            }
        }
        return out;
    }

    /** 썬데이 공지가 이어 둔 가이드의 이름 (없으면 null) */
    static String topic(String contents) {
        if (contents == null) {
            return null;
        }
        Matcher matcher = GUIDE.matcher(contents.length() > 200_000 ? contents.substring(0, 200_000) : contents);
        return matcher.find() ? clean(matcher.group(1), 30) : null;
    }

    /** 게임 점검·패치 공지의 종류: maintenance(점검·클라이언트 패치), patch(마이너 패치). 게임 점검이 아니면 null */
    static String maintenanceKind(String title) {
        String plain = Normalizer.normalize(title, Normalizer.Form.NFKC);
        String bare = PREFIX.matcher(plain).replaceFirst("");
        if (NOT_GAME.matcher(bare).find()) {
            return null;
        }
        // 끝났다는 꼬리표가 붙었거나 제목에 날짜(12/10(목))가 있는 점검·패치 공지만 고른다 ("점검 중 발생한 오류 안내" 같은 글은 뺀다)
        boolean dated = DONE.matcher(plain).find() || DAY.matcher(bare).find();
        if (!dated) {
            return null;
        }
        if (MAINTENANCE.matcher(bare).find()) {
            return "maintenance";
        }
        return PATCH.matcher(bare).find() ? "patch" : null;
    }

    static boolean done(String title) {
        return DONE.matcher(Normalizer.normalize(title, Normalizer.Form.NFKC)).find();
    }

    /** 눈에 안 보이는 글자를 빼고 빈칸을 하나로 줄인 뒤 길이를 자른다 */
    static String clean(String text, int max) {
        String plain = text.replaceAll("[\\p{Cntrl}\\u200B-\\u200F\\u202A-\\u202E\\u2066-\\u2069\\uFEFF]", " ").replace('\u00A0', ' ')
                .replaceAll("\\s+", " ").strip();
        return plain.length() > max ? plain.substring(0, max).strip() + "…" : plain;
    }

    private static String unescape(String text) {
        Matcher number = NUMERIC.matcher(text);
        StringBuilder out = new StringBuilder();
        while (number.find()) {
            int code = Integer.parseInt(number.group(1));
            number.appendReplacement(out, Matcher.quoteReplacement(Character.isValidCodePoint(code) && code >= 32 ? Character.toString(code) : " "));
        }
        number.appendTail(out);
        return out.toString().replace("&nbsp;", " ").replace("&middot;", "·").replace("&apos;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'")
                .replace("&amp;", "&");
    }
}
