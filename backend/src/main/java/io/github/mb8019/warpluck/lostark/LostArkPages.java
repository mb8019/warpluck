package io.github.mb8019.warpluck.lostark;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.web.util.HtmlUtils;

/**
 * 로스트아크 공식 홈페이지의 목록 페이지를 읽는다. 시각은 글자가 아니라 data-utc 값으로 적혀 있다:
 * <pre>
 * &lt;span class="tz-convert" data-utc="2026-12-24T21:00:00Z" …&gt;2026.12.25 06:00&lt;/span&gt;
 * </pre>
 * 바깥에서 온 글이라 길이를 자르고, 링크는 공식 홈페이지의 것만 만든다
 */
final class LostArkPages {

    static final String SITE = "https://lostark.game.onstove.com";
    static final int MAX_TITLE = 120;
    private static final int MAX_LABEL = 30;
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    /** 목록이 정말 비었을 때의 줄 ("해당 게시물이 없습니다."). 이것도 없이 한 줄도 못 읽었으면 목록의 모양이 달라진 것이다 */
    private static final String NOTHING = "list__item--empty";
    private static final Pattern LINK = Pattern.compile("<a\\s[^>]{0,200}?href=\"([^\"]{1,300})\"");
    private static final Pattern PATH = Pattern.compile("/(?:News|Event|Shop|Promotion)/[A-Za-z0-9/_-]{1,120}");
    private static final Pattern TITLE = Pattern.compile("<span class=\"list__title\">(.{1,600}?)</span>", Pattern.DOTALL);
    private static final Pattern FLAG = Pattern.compile("list__flag--([a-z]{1,20})");
    private static final Pattern CATEGORY = Pattern.compile("class=\"icon icon--([a-z]{1,20})\"");
    /** 이벤트 기간(list__term)과 그 밖의 기간(list__receive) */
    private static final Pattern PERIOD = Pattern.compile("<div class=\"list__(term|receive)\">(.{1,1500}?)</div>", Pattern.DOTALL);
    private static final Pattern LABEL = Pattern.compile("<strong>(.{1,200}?)</strong>", Pattern.DOTALL);
    private static final Pattern UTC = Pattern.compile("data-utc=\"([0-9T:.Z-]{10,40})\"");
    private static final Pattern TAG = Pattern.compile("<[^>]{0,2000}>");
    /** [점검 시간] 2026-12-25(금) 06:00 ~ 2026-12-25(금) 07:00 (1시간) */
    private static final String AT = "(\\d{4})-(\\d{1,2})-(\\d{1,2})\\s*\\(.\\)\\s*(\\d{1,2}):(\\d{2})";
    private static final Pattern MAINTENANCE = Pattern.compile("점검\\s*시간\\s*]?\\s*" + AT + "\\s*~\\s*(?:" + AT + "|(\\d{1,2}):(\\d{2}))");

    private LostArkPages() {
    }

    /** 이벤트 목록의 한 줄. shop이면 상점 판매 */
    record Item(boolean shop, LostArkNews.Event event) {
    }

    /** 공지 목록의 한 줄. category는 notice(공지), check(점검), update(상점), event(이벤트) */
    record Post(String category, String path, String title, Instant postedAt) {
    }

    /** 진행 중 이벤트 한 쪽. 이벤트 목록이 아니거나(점검 안내 페이지 등) 한 줄도 읽지 못했으면 null */
    static List<Item> events(String html) {
        List<String> rows = rows(html, "list--event");
        if (rows == null) {
            return null;
        }
        List<Item> out = new ArrayList<>();
        for (String row : rows) {
            String title = title(row);
            String path = path(row);
            if (title == null || path == null) {
                continue;
            }
            Instant startsAt = null;
            Instant endsAt = null;
            List<LostArkNews.Extra> extra = new ArrayList<>();
            Matcher period = PERIOD.matcher(row);
            while (period.find()) {
                // 시작과 끝이 모두 적힌 것만 끝을 안다 ("2026.12.23 06:00 ~ 별도 안내 시까지"는 시각이 하나다)
                List<Instant> times = times(period.group(2));
                Instant end = times.size() > 1 ? times.get(1) : null;
                if (period.group(1).equals("term")) {
                    startsAt = times.isEmpty() ? null : times.getFirst();
                    endsAt = end;
                } else if (end != null) {
                    Matcher label = LABEL.matcher(period.group(2));
                    extra.add(new LostArkNews.Extra(label.find() ? clean(label.group(1), MAX_LABEL) : "다른 기간", end));
                }
            }
            Matcher flag = FLAG.matcher(row);
            out.add(new Item(flag.find() && flag.group(1).equals("shop"),
                    new LostArkNews.Event(path, title, SITE + path, startsAt, endsAt, List.copyOf(extra))));
        }
        return out.isEmpty() && !html.contains(NOTHING) ? null : out;
    }

    /** 공지 목록 한 쪽 (맨 위에 고정된 공지도 섞여 있다: 같은 글은 한 번만). 읽지 못했으면 null */
    static List<Post> notices(String html) {
        List<String> rows = rows(html, "list--default");
        if (rows == null) {
            return null;
        }
        List<Post> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String row : rows) {
            String title = title(row);
            String path = path(row);
            Matcher category = CATEGORY.matcher(row);
            List<Instant> times = times(row);
            if (title != null && path != null && category.find() && !times.isEmpty() && seen.add(path)) {
                out.add(new Post(category.group(1), path, title, times.getLast()));
            }
        }
        return out.isEmpty() && !html.contains(NOTHING) ? null : out;
    }

    /** 점검 공지 본문의 점검 시간 [시작, 끝]. 못 읽으면 null */
    static Instant[] maintenance(String html) {
        int body = html == null ? -1 : html.indexOf("class=\"fr-view\"");
        if (body < 0) {
            return null;
        }
        String text = clean(html.substring(body, Math.min(html.length(), body + 20_000)), 4_000);
        Matcher at = MAINTENANCE.matcher(text);
        if (!at.find()) {
            return null;
        }
        try {
            LocalDate day = LocalDate.of(number(at, 1), number(at, 2), number(at, 3));
            Instant start = time(day, number(at, 4), number(at, 5));
            Instant end = at.group(6) == null ? time(day, number(at, 11), number(at, 12))
                    : time(LocalDate.of(number(at, 6), number(at, 7), number(at, 8)), number(at, 9), number(at, 10));
            return end.isAfter(start) ? new Instant[] {start, end} : null;
        } catch (DateTimeException e) {
            return null;
        }
    }

    private static int number(Matcher matcher, int group) {
        return Integer.parseInt(matcher.group(group));
    }

    /** 24:00은 다음 날 0시 */
    private static Instant time(LocalDate day, int hour, int minute) {
        return hour == 24 && minute == 0 ? day.plusDays(1).atStartOfDay(KST).toInstant() : day.atTime(LocalTime.of(hour, minute)).atZone(KST).toInstant();
    }

    /** 목록의 줄들. 그 목록이 페이지에 없으면 null */
    private static List<String> rows(String html, String list) {
        int start = html == null ? -1 : html.indexOf("class=\"list " + list);
        if (start < 0) {
            return null;
        }
        int end = html.indexOf("class=\"pagination", start);
        String[] rows = html.substring(start, end < 0 ? html.length() : end).split("<li[\\s>]");
        return List.of(rows).subList(1, rows.length);
    }

    private static String title(String row) {
        Matcher title = TITLE.matcher(row);
        String clean = title.find() ? clean(title.group(1), MAX_TITLE) : "";
        return clean.isEmpty() ? null : clean;
    }

    /** 공식 홈페이지 안의 주소 (쿼리는 뗀다). 바깥 주소면 null */
    private static String path(String row) {
        Matcher link = LINK.matcher(row);
        if (!link.find()) {
            return null;
        }
        String href = link.group(1);
        String path = (href.startsWith(SITE + "/") ? href.substring(SITE.length()) : href).replaceFirst("[?#].*$", "");
        // 고정된 공지는 같은 글을 다른 주소(NoticeViews)로 잇는다: 하나로 맞춰서 두 번 나오지 않게 한다
        return PATH.matcher(path).matches() ? path.replace("/NoticeViews/", "/Views/") : null;
    }

    private static List<Instant> times(String html) {
        List<Instant> out = new ArrayList<>();
        Matcher utc = UTC.matcher(html);
        while (utc.find()) {
            try {
                out.add(Instant.parse(utc.group(1)));
            } catch (DateTimeException e) {
                // 읽을 수 없는 시각은 없는 것으로 본다
            }
        }
        return out;
    }

    private static String clean(String html, int max) {
        String text = HtmlUtils.htmlUnescape(TAG.matcher(html).replaceAll(" ")).replace('\u00a0', ' ').replaceAll("[\\s\\p{Cntrl}]+", " ").strip();
        return text.length() > max ? text.substring(0, max).strip() + "…" : text;
    }
}
