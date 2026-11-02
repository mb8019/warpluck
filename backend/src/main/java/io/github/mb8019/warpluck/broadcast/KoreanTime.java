package io.github.mb8019.warpluck.broadcast;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 공지 글에 적힌 방송 시각(한국 시간)을 읽는다.
 * <ul>
 * <li>"2026년 10월 23일 21:00(한국 시간)" (원신)
 * <li>"2026/10/30 20:30 (한국 시간)" (스타레일)
 * <li>"10월 9일 20:30(KST)" (젠레스, 연도 없음)
 * <li>"11월 7일(토) 낮 12시", "11월 8일 오후 7시 30분" (블루 아카이브)
 * </ul>
 * 날짜 바로 뒤에 시각이 있어야 방송 시각으로 본다 (날짜만 있는 행사 기간이나 "4.7 버전" 같은 숫자는 고르지 않는다).
 * 연도가 없으면 공지를 올린 해로 보고, 그 날짜가 공지보다 한 달 넘게 앞서면 다음 해로 본다 (12월 공지의 1월 방송).
 */
final class KoreanTime {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private static final Pattern DATE = Pattern.compile(
            "(?:(\\d{4})\\s*년\\s*)?(\\d{1,2})\\s*월\\s*(\\d{1,2})\\s*일|(\\d{4})\\s*[/.-]\\s*(\\d{1,2})\\s*[/.-]\\s*(\\d{1,2})");
    /** 날짜 바로 뒤: 요일 "(토)"·"토요일", "오후"·"낮" 같은 말, 그리고 "20:30"이나 "7시 30분"·"7시 반" */
    private static final Pattern TIME = Pattern.compile(
            "\\s*(?:\\(\\s*[월화수목금토일]\\s*\\)|[월화수목금토일]요일)?\\s*(오전|오후|낮|저녁|밤|새벽)?\\s*"
                    + "(?:(\\d{1,2})\\s*:\\s*(\\d{2})|(\\d{1,2})\\s*시(?:\\s*(\\d{1,2})\\s*분|\\s*(반))?)");

    private KoreanTime() {
    }

    /** 글에서 찾은 방송 시각 하나와 그 자리 */
    record Found(Instant at, int start, int end) {
    }

    /** 처음 나오는 방송 시각 */
    static Found first(String text, Instant postedAt) {
        List<Found> all = all(text, postedAt, 1);
        return all.isEmpty() ? null : all.getFirst();
    }

    /** 나오는 순서대로 (최대 limit개) */
    static List<Found> all(String text, Instant postedAt, int limit) {
        List<Found> out = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return out;
        }
        LocalDate posted = postedAt.atZone(KST).toLocalDate();
        Matcher date = DATE.matcher(text);
        while (date.find() && out.size() < limit) {
            Matcher time = TIME.matcher(text).region(date.end(), Math.min(text.length(), date.end() + 40));
            if (!time.lookingAt()) {
                continue;
            }
            LocalDateTime at = toDateTime(date, time, posted);
            if (at != null) {
                out.add(new Found(at.atZone(KST).toInstant(), date.start(), time.end()));
            }
        }
        return out;
    }

    private static LocalDateTime toDateTime(Matcher date, Matcher time, LocalDate posted) {
        try {
            boolean slashed = date.group(4) != null;
            String yearText = slashed ? date.group(4) : date.group(1);
            int month = Integer.parseInt(slashed ? date.group(5) : date.group(2));
            int day = Integer.parseInt(slashed ? date.group(6) : date.group(3));
            LocalDate day0;
            if (yearText != null) {
                day0 = LocalDate.of(Integer.parseInt(yearText), month, day);
            } else {
                day0 = LocalDate.of(posted.getYear(), month, day);
                if (day0.isBefore(posted.minusMonths(1))) {
                    day0 = day0.plusYears(1);
                }
            }
            LocalTime clock = clock(time);
            if (clock == null) {
                // "밤 12시"는 그날 끝(다음 날 0시)
                return isMidnight(time) ? day0.plusDays(1).atStartOfDay() : null;
            }
            return day0.atTime(clock);
        } catch (DateTimeException | NumberFormatException e) {
            return null;
        }
    }

    private static boolean isMidnight(Matcher time) {
        return "밤".equals(time.group(1)) && "12".equals(hourText(time)) && minute(time) == 0;
    }

    private static String hourText(Matcher time) {
        return time.group(2) != null ? time.group(2) : time.group(4);
    }

    private static int minute(Matcher time) {
        if (time.group(3) != null) {
            return Integer.parseInt(time.group(3));
        }
        if (time.group(5) != null) {
            return Integer.parseInt(time.group(5));
        }
        return time.group(6) != null ? 30 : 0;
    }

    /** 오전·오후 같은 말을 24시간으로 바꾼다. 이상한 값이면 null */
    private static LocalTime clock(Matcher time) {
        int hour = Integer.parseInt(hourText(time));
        int minute = minute(time);
        String part = time.group(1);
        if (part != null) {
            if (hour < 1 || hour > 12) {
                return null;
            }
            switch (part) {
                case "오후", "저녁" -> hour = hour == 12 ? 12 : hour + 12;
                case "밤" -> {
                    if (hour == 12) {
                        return null;
                    }
                    // "밤 1시"는 새벽 1시로도 쓰지만 방송 공지에서는 거의 없다. 밤 6~11시만 저녁으로 본다
                    hour = hour >= 6 ? hour + 12 : hour;
                }
                // "낮 12시"는 정오, "낮 1시"부터는 오후
                case "낮" -> hour = hour == 12 ? 12 : hour <= 6 ? hour + 12 : hour;
                default -> hour = hour == 12 ? 0 : hour;
            }
        }
        if (hour > 23 || minute > 59) {
            return null;
        }
        return LocalTime.of(hour, minute);
    }
}
