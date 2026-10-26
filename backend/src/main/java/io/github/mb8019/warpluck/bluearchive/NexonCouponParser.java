package io.github.mb8019.warpluck.bluearchive;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.web.util.HtmlUtils;

/**
 * 블루 아카이브 공식 커뮤니티(넥슨 포럼) 공지 한 편에서 쿠폰 번호·보상·사용 기한을 읽는다.
 *
 * <p>공지는 두 모양으로 나온다.
 * <ul>
 *   <li>새 쿠폰 안내(진행 이벤트): "○○ 쿠폰 번호" 표 아래 칸에 코드, 보상은 따로 "○○ 선물" 표에</li>
 *   <li>유효 기간 안내(공지사항): "쿠폰 번호 | 보상" 표에 코드와 보상이 한 줄씩</li>
 * </ul>
 * 기한은 본문의 "쿠폰 번호는 11월 9일(월) 오후 11시 59분까지"를 먼저 보고, 없으면 제목의 "(~10/9 23:59)", 그다음 행사 기간의 끝을 쓴다.
 */
final class NexonCouponParser {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private static final Pattern TABLE = Pattern.compile("<table\\b[^>]*>(.*?)</table>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
    private static final Pattern ROW = Pattern.compile("<tr\\b[^>]*>(.*?)</tr>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
    private static final Pattern CELL = Pattern.compile("<t[dh]\\b[^>]*>(.*?)</t[dh]>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
    private static final Pattern LINE_BREAK = Pattern.compile("<br\\s*/?>|</p>|</div>|</li>|</h\\d>|</tr>", Pattern.CASE_INSENSITIVE);
    private static final Pattern TAG = Pattern.compile("<[^>]+>");
    /** 쿠폰 번호: 영문 대문자·숫자 6~20자, 영문이 두 글자 이상 (표 칸 하나가 통째로 이 모양일 때만 코드로 본다) */
    private static final Pattern CODE = Pattern.compile("(?=(?:[0-9]*[A-Z]){2})[A-Z0-9]{6,20}");
    /** 표가 아닌 문장에 "쿠폰 번호: ABCDEF" 로 적힌 경우 */
    private static final Pattern INLINE_CODE = Pattern.compile("쿠폰\\s*번호\\s*[:：]\\s*([A-Z0-9]{6,20})\\b");
    /** 보상 한 줄: "청휘석 600개" */
    private static final Pattern REWARD = Pattern.compile(".*\\d[\\d,]*\\s*개$");
    private static final String TIME = "(\\d{1,2})월\\s*(\\d{1,2})일\\s*(?:\\([^)]{1,3}\\)\\s*)?(오전|오후|낮|밤|새벽)?\\s*(?:(\\d{1,2})시(?:\\s*(\\d{1,2})분)?)?";
    private static final Pattern USE_UNTIL = Pattern.compile("쿠폰\\s*번호는\\s*" + TIME + "\\s*까지");
    private static final Pattern TITLE_UNTIL = Pattern.compile("\\(\\s*~\\s*(\\d{1,2})/(\\d{1,2})(?:\\s+(\\d{1,2}):(\\d{2}))?\\s*\\)");
    private static final Pattern PERIOD_END = Pattern.compile("기간[^~]{0,60}~\\s*" + TIME);

    private NexonCouponParser() {
    }

    /** 공지에서 찾은 쿠폰 하나. 기한을 모르면 expiresAt은 null (이 시각부터 쓸 수 없다) */
    record Coupon(String code, List<String> rewards, Instant expiresAt) {
    }

    static List<Coupon> parse(String title, String html, Instant postedAt) {
        String content = html == null ? "" : html;
        String text = flatten(content);
        if (!text.contains("쿠폰 번호") && !text.contains("쿠폰번호")) {
            return List.of();
        }
        Map<String, List<String>> found = new LinkedHashMap<>();
        List<String> looseRewards = new ArrayList<>();
        Matcher table = TABLE.matcher(content);
        while (table.find()) {
            List<List<List<String>>> rows = rows(table.group(1));
            boolean couponTable = rows.stream().flatMap(List::stream).flatMap(List::stream).anyMatch(line -> line.contains("쿠폰"));
            boolean hasCode = false;
            for (List<List<String>> row : rows) {
                for (int i = 0; i < row.size(); i++) {
                    List<String> cell = row.get(i);
                    if (!couponTable || cell.size() != 1 || !CODE.matcher(cell.getFirst()).matches()) {
                        continue;
                    }
                    hasCode = true;
                    List<String> rewards = new ArrayList<>();
                    for (int j = i + 1; j < row.size(); j++) {
                        List<String> other = row.get(j);
                        if (other.size() == 1 && CODE.matcher(other.getFirst()).matches()) {
                            break;
                        }
                        rewards.addAll(other);
                    }
                    found.merge(cell.getFirst(), rewards, (before, after) -> before.isEmpty() ? after : before);
                }
            }
            if (!hasCode) {
                rows.stream().flatMap(List::stream).flatMap(List::stream)
                        .filter(line -> REWARD.matcher(line).matches())
                        .forEach(looseRewards::add);
            }
        }
        Matcher inline = INLINE_CODE.matcher(text);
        while (inline.find()) {
            found.putIfAbsent(inline.group(1), List.of());
        }
        if (found.isEmpty()) {
            return List.of();
        }
        // 코드가 하나뿐이면 따로 있는 선물 표의 보상이 그 코드의 보상이다 (여럿이면 어느 코드 것인지 알 수 없어 비워 둔다)
        if (found.size() == 1 && found.values().iterator().next().isEmpty()) {
            found.replaceAll((code, rewards) -> List.copyOf(looseRewards));
        }
        Instant expiresAt = expiry(title == null ? "" : title, text, postedAt);
        return found.entrySet().stream().map(entry -> new Coupon(entry.getKey(), List.copyOf(entry.getValue()), expiresAt)).toList();
    }

    private static List<List<List<String>>> rows(String tableHtml) {
        List<List<List<String>>> rows = new ArrayList<>();
        Matcher row = ROW.matcher(tableHtml);
        while (row.find()) {
            List<List<String>> cells = new ArrayList<>();
            Matcher cell = CELL.matcher(row.group(1));
            while (cell.find()) {
                List<String> lines = lines(cell.group(1));
                if (!lines.isEmpty()) {
                    cells.add(lines);
                }
            }
            rows.add(cells);
        }
        return rows;
    }

    /** 칸 하나의 글을 줄 단위로 (빈 줄은 뺀다) */
    private static List<String> lines(String html) {
        String text = HtmlUtils.htmlUnescape(TAG.matcher(LINE_BREAK.matcher(html).replaceAll("\n")).replaceAll(""));
        return Arrays.stream(text.split("\n"))
                .map(line -> line.replace(' ', ' ').replaceAll("\\s+", " ").strip())
                .filter(line -> !line.isEmpty())
                .toList();
    }

    /** 본문 전체를 한 줄로 (태그 사이에 나뉜 문장도 이어서 찾을 수 있게) */
    private static String flatten(String html) {
        String text = HtmlUtils.htmlUnescape(TAG.matcher(LINE_BREAK.matcher(html).replaceAll(" ")).replaceAll(" "));
        return text.replace(' ', ' ').replaceAll("\\s+", " ").strip();
    }

    static Instant expiry(String title, String text, Instant postedAt) {
        LocalDate posted = postedAt.atZone(KST).toLocalDate();
        Matcher use = USE_UNTIL.matcher(text);
        if (use.find()) {
            return deadline(posted, use);
        }
        Matcher inTitle = TITLE_UNTIL.matcher(title);
        if (inTitle.find()) {
            LocalDate date = dateNear(posted, Integer.parseInt(inTitle.group(1)), Integer.parseInt(inTitle.group(2)));
            if (date == null) {
                return null;
            }
            if (inTitle.group(3) == null) {
                return date.plusDays(1).atStartOfDay(KST).toInstant();
            }
            return endOfMinute(date, Integer.parseInt(inTitle.group(3)), Integer.parseInt(inTitle.group(4)));
        }
        Matcher period = PERIOD_END.matcher(text);
        if (period.find()) {
            return deadline(posted, period);
        }
        return null;
    }

    /** "11월 9일(월) 오후 11시 59분" — 그 분이 끝날 때까지 쓸 수 있다. 시각이 없으면 그날 끝까지 */
    private static Instant deadline(LocalDate posted, Matcher match) {
        LocalDate date = dateNear(posted, Integer.parseInt(match.group(1)), Integer.parseInt(match.group(2)));
        if (date == null) {
            return null;
        }
        if (match.group(4) == null) {
            return date.plusDays(1).atStartOfDay(KST).toInstant();
        }
        int hour = Integer.parseInt(match.group(4));
        String meridiem = match.group(3);
        if (meridiem != null) {
            hour = switch (meridiem) {
                case "오후", "밤" -> hour < 12 ? hour + 12 : hour;
                case "낮" -> hour < 7 ? hour + 12 : hour;
                default -> hour == 12 ? 0 : hour;
            };
        }
        if (match.group(5) == null) {
            return hour >= 24 ? null : LocalDateTime.of(date, LocalTime.of(hour, 0)).atZone(KST).toInstant();
        }
        return endOfMinute(date, hour, Integer.parseInt(match.group(5)));
    }

    private static Instant endOfMinute(LocalDate date, int hour, int minute) {
        if (hour > 23 || minute > 59) {
            return null;
        }
        return LocalDateTime.of(date, LocalTime.of(hour, minute)).plusMinutes(1).atZone(KST).toInstant();
    }

    /** 공지에는 연도가 없다: 올린 날 근처의 그 날짜 (연말 공지의 "1월 5일"은 다음 해) */
    private static LocalDate dateNear(LocalDate posted, int month, int day) {
        if (month < 1 || month > 12 || day < 1 || day > 31) {
            return null;
        }
        LocalDate date;
        try {
            date = LocalDate.of(posted.getYear(), month, day);
        } catch (java.time.DateTimeException e) {
            return null;
        }
        return date.isBefore(posted.minusDays(31)) ? date.plusYears(1) : date;
    }
}
