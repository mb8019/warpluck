package io.github.mb8019.warpluck.limbus;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import tools.jackson.databind.JsonNode;

/**
 * 스팀 뉴스 API(GetNewsForApp)의 공지. 림버스 컴퍼니와 길티기어 -Strive- 소식 화면이 같이 쓴다.
 * 림버스 컴퍼니(프로젝트문) 공지는 본문 대부분이 이미지라서 제목에서 날짜·종류·발푸르기스의 밤 회차를 읽는다.
 * 예: "2026.10.29 (KST) New Identity Preview", "2026, Oct. 29th Scheduled Update Notice", "New Event - The 9th Walpurgis Night"
 */
public final class SteamNews {

    static final int MAX_TITLE = 200;
    private static final Pattern GID = Pattern.compile("\\d{1,20}");
    private static final Pattern DOTTED_DATE = Pattern.compile("(\\d{4})\\.(\\d{1,2})\\.(\\d{1,2})\\s*\\(KST\\)");
    private static final Pattern WORDED_DATE = Pattern.compile("(\\d{4}),\\s*([A-Za-z]{3})[a-z]*\\.?\\s+(\\d{1,2})(?:st|nd|rd|th)?\\b");
    private static final Pattern WALPURGIS = Pattern.compile(
            "(\\d{1,3})(?:st|nd|rd|th)\\s+Walpurgis|제\\s*(\\d{1,3})\\s*회\\s*발푸르기스", Pattern.CASE_INSENSITIVE);
    /** [img]{STEAM_CLAN_IMAGE}/…[/img] 와 [img src="{STEAM_CLAN_IMAGE}/…"][/img] (새 스팀 편집기) */
    private static final Pattern IMAGE = Pattern.compile(
            "\\[img(?:\\s+src=\"|])\\{STEAM_CLAN_IMAGE}/(\\d{1,12}/[0-9a-f]{20,64}\\.(?:png|jpg|jpeg|gif|webp))", Pattern.CASE_INSENSITIVE);
    private static final Pattern BB_TAG = Pattern.compile("\\[/?(?:[a-zA-Z0-9]+|\\*)(?:[= ][^\\]]*)?]");
    private static final Pattern URL_TEXT = Pattern.compile("https?://\\S+");
    private static final Pattern YOUTUBE = Pattern.compile("\\[previewyoutube=([A-Za-z0-9_-]{11})[;\\]]");
    private static final Map<String, Integer> MONTHS = Map.ofEntries(
            Map.entry("jan", 1), Map.entry("feb", 2), Map.entry("mar", 3), Map.entry("apr", 4), Map.entry("may", 5), Map.entry("jun", 6),
            Map.entry("jul", 7), Map.entry("aug", 8), Map.entry("sep", 9), Map.entry("oct", 10), Map.entry("nov", 11), Map.entry("dec", 12));

    private SteamNews() {
    }

    /** 공지 하나. contents는 스팀 BBCode 글 그대로 (이미지·영상 자리와 요약만 쓴다) */
    public record Post(String gid, String title, Instant postedAt, String contents) {
    }

    /** API 응답에서 공지를 꺼낸다 (최신 먼저). 공지 목록이 아니면 IllegalArgumentException */
    public static List<Post> parse(JsonNode root) {
        JsonNode items = root.path("appnews").path("newsitems");
        if (!items.isArray()) {
            throw new IllegalArgumentException("no news items");
        }
        List<Post> posts = new ArrayList<>();
        for (JsonNode item : items) {
            String gid = item.path("gid").isString() || item.path("gid").isNumber() ? item.path("gid").asString().strip() : "";
            String title = item.path("title").isString() ? item.path("title").asString().replaceAll("\\s+", " ").strip() : "";
            long date = item.path("date").isNumber() ? item.path("date").asLong() : -1;
            if (!GID.matcher(gid).matches() || title.isEmpty() || date <= 0) {
                continue;
            }
            if (title.length() > MAX_TITLE) {
                title = title.substring(0, MAX_TITLE) + "…";
            }
            String contents = item.path("contents").isString() ? item.path("contents").asString() : "";
            posts.add(new Post(gid, title, Instant.ofEpochSecond(date), contents));
        }
        posts.sort((a, b) -> b.postedAt().compareTo(a.postedAt()));
        return List.copyOf(posts);
    }

    /** 제목으로 나눈 종류 (화면에서 한국어 꼬리표로 바꾼다) */
    static String kind(String title) {
        String t = title.toLowerCase(Locale.ROOT);
        if (t.contains("walpurgis")) {
            return "walpurgis";
        }
        if (t.matches(".*new (identity|identities|e\\.g\\.o).*")) {
            return "extraction";
        }
        if (t.contains("hotfix") || t.contains("known issue")) {
            return "fix";
        }
        if (t.contains("update") || t.matches(".*\\bver\\.\\s*\\d.*")) {
            return "update";
        }
        if (t.matches(".*\\b(pv|teaser|trailer)\\b.*")) {
            return "video";
        }
        if (t.contains("event") || t.contains("new content")) {
            return "event";
        }
        return "notice";
    }

    /** 제목에 적힌 날짜 (한국 시간). "2026.10.29 (KST)" 또는 "2026, Oct. 29th". 없거나 말이 안 되면 null */
    static LocalDate titleDate(String title) {
        Matcher dotted = DOTTED_DATE.matcher(title);
        try {
            if (dotted.find()) {
                return LocalDate.of(Integer.parseInt(dotted.group(1)), Integer.parseInt(dotted.group(2)), Integer.parseInt(dotted.group(3)));
            }
            Matcher worded = WORDED_DATE.matcher(title);
            if (worded.find()) {
                Integer month = MONTHS.get(worded.group(2).toLowerCase(Locale.ROOT));
                if (month != null) {
                    return LocalDate.of(Integer.parseInt(worded.group(1)), month, Integer.parseInt(worded.group(3)));
                }
            }
        } catch (DateTimeException | NumberFormatException e) {
            return null;
        }
        return null;
    }

    /** "The 9th Walpurgis Night", "제9회 발푸르기스의 밤" → 9 */
    static Integer walpurgisNumber(String text) {
        Matcher matcher = WALPURGIS.matcher(text == null ? "" : text);
        if (!matcher.find()) {
            return null;
        }
        return Integer.valueOf(matcher.group(1) != null ? matcher.group(1) : matcher.group(2));
    }

    /** 글의 첫 이미지 주소 (스팀 공지 이미지 서버만). 없으면 null */
    public static String firstImage(String contents, String imageBase) {
        Matcher matcher = IMAGE.matcher(contents);
        if (!matcher.find() || imageBase == null || !imageBase.strip().matches("https://[^\\s?#]+")) {
            return null;
        }
        String base = imageBase.strip();
        return (base.endsWith("/") ? base : base + "/") + matcher.group(1);
    }

    /** 글에 넣은 유튜브 영상 번호 ([previewyoutube=…]). 없으면 null */
    static String youtubeId(String contents) {
        Matcher matcher = YOUTUBE.matcher(contents);
        return matcher.find() ? matcher.group(1) : null;
    }

    public static String url(int appId, String gid) {
        return "https://store.steampowered.com/news/app/" + appId + "/view/" + gid;
    }

    /** 본문 앞부분 글 (BBCode·주소를 지우고 max자까지, 단어 중간에서 자르지 않는다). 글이 없으면 null */
    public static String summary(String contents, int max) {
        if (contents == null || contents.isBlank()) {
            return null;
        }
        String text = BB_TAG.matcher(contents).replaceAll(" ");
        text = URL_TEXT.matcher(text).replaceAll(" ").replace('\u3000', ' ').replaceAll("\\s+", " ").strip();
        if (text.isEmpty()) {
            return null;
        }
        if (text.length() <= max) {
            return text;
        }
        int cut = text.lastIndexOf(' ', max);
        return text.substring(0, cut > max / 2 ? cut : max).strip() + "…";
    }
}
