package io.github.mb8019.warpluck.broadcast;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.web.util.HtmlUtils;

/**
 * 블루 아카이브 한섭 공식 커뮤니티(넥슨 포럼)의 방송 공지에서 방송 시각과 주소를 읽는다.
 * 예: "[특별 생방송] ‘5주년 특별 생방송’ 사전 안내" 본문의 "방송 일시" 표 "11월 7일(토) 낮 12시 | [토요일 특별 생방송 바로가기]".
 *
 * <p>공지 하나에 방송이 여럿이면(이틀 방송) 시각마다 하나씩 만들고, 유튜브 방송 주소를 나온 순서대로 짝짓는다.
 */
final class NexonBroadcasts {

    private static final Pattern TITLE = Pattern.compile("생방송|특별\\s*방송|라이브\\s*방송|방송\\s*안내");
    private static final Pattern NOT_NOTICE = Pattern.compile("당첨|결과|다시\\s*보기|이벤트\\s*안내|퀴즈|기대평|댓글");
    private static final Pattern PREFIX = Pattern.compile("^\\s*(?:\\[[^\\]]*\\]\\s*|\\([^)]*\\)\\s*)+");
    private static final Pattern SUFFIX = Pattern.compile("\\s*(?:사전\\s*)?(?:안내|예고|공지)\\s*$");
    private static final Pattern QUOTES = Pattern.compile("[‘’'\"“”「」『』]");
    private static final Pattern SCHEDULE = Pattern.compile("방송\\s*(?:일시|시간|일정)|일시\\s*[:：]");
    private static final Pattern LINE_BREAK = Pattern.compile("<br\\s*/?>|</p>|</div>|</li>|</h\\d>|</tr>|</td>|</th>", Pattern.CASE_INSENSITIVE);
    private static final Pattern TAG = Pattern.compile("<[^>]+>");
    /** 공지 하루 전부터 60일 뒤까지만 방송 시각으로 본다 */
    private static final Duration BEFORE = Duration.ofDays(1);
    private static final Duration AFTER = Duration.ofDays(60);
    /** 공지 하나에서 읽는 방송 수 */
    static final int MAX_PER_NOTICE = 6;

    private NexonBroadcasts() {
    }

    /** 방송 공지 제목인지 */
    static boolean isBroadcast(String title) {
        String plain = HtmlUtils.htmlUnescape(title == null ? "" : title);
        return TITLE.matcher(plain).find() && !NOT_NOTICE.matcher(plain).find();
    }

    /** "5주년 특별 생방송" */
    static String cleanTitle(String title) {
        String plain = HtmlUtils.htmlUnescape(title == null ? "" : title).strip();
        String out = SUFFIX.matcher(QUOTES.matcher(PREFIX.matcher(plain).replaceFirst("")).replaceAll("")).replaceFirst("").strip();
        return out.isEmpty() ? plain : out;
    }

    /**
     * 공지 한 편의 방송들 (시각을 하나도 못 읽으면 빈 목록)
     *
     * @param noticeUrl 공지 주소
     */
    static List<Broadcast> parse(String threadId, String title, String html, Instant postedAt, String noticeUrl) {
        String content = html == null ? "" : html;
        String text = flatten(content);
        Matcher schedule = SCHEDULE.matcher(text);
        String from = schedule.find() ? text.substring(schedule.start()) : text;
        List<Instant> times = new ArrayList<>();
        Set<Instant> seen = new HashSet<>();
        for (KoreanTime.Found found : KoreanTime.all(from, postedAt, MAX_PER_NOTICE * 2)) {
            if (found.at().isBefore(postedAt.minus(BEFORE)) || found.at().isAfter(postedAt.plus(AFTER))) {
                continue;
            }
            if (seen.add(found.at()) && times.size() < MAX_PER_NOTICE) {
                times.add(found.at());
            }
        }
        if (times.isEmpty()) {
            return List.of();
        }
        List<String> streams = Links.streams(content);
        String channel = Links.channel(content);
        String fallback = channel != null ? channel : Links.CHANNELS.get("bluearchive-kr");
        String name = cleanTitle(title);
        boolean sameDay = times.stream().map(at -> LocalDate.ofInstant(at, KoreanTime.KST)).distinct().count() < times.size();
        List<Broadcast> out = new ArrayList<>();
        for (int i = 0; i < times.size(); i++) {
            String watch = streams.size() == times.size() ? streams.get(i) : streams.size() == 1 ? streams.getFirst() : fallback;
            String part = times.size() == 1 ? "" : " (" + (i + 1) + (sameDay ? "부)" : "일차)");
            out.add(new Broadcast("bluearchive-kr-" + threadId + "-" + (i + 1), "bluearchive", "kr", name + part, times.get(i), watch,
                    noticeUrl, postedAt));
        }
        return out;
    }

    /** 표 칸·문단을 줄로 바꾸고 태그를 지운 글 */
    static String flatten(String html) {
        String text = TAG.matcher(LINE_BREAK.matcher(html).replaceAll("\n")).replaceAll("");
        text = HtmlUtils.htmlUnescape(text).replace(' ', ' ');
        return text.replaceAll("[ \\t\\x0B\\f\\r]+", " ").replaceAll("\\s*\\n\\s*", "\n").strip();
    }
}
