package io.github.mb8019.warpluck.eternalreturn;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 이터널 리턴 공지에서 쿠폰을 읽는다. 공지에는 이렇게 적혀 있다:
 * <pre>
 * - 쿠폰 번호: BUNNYSUA1015
 * - 쿠폰 유효 기간: 10월 19일 05:00 (KST)까지
 * - 쿠폰 리워드: 200이벤트NP(3일) + 연구소 데이터 박스 + A-coin 부스트(1일) + XP 부스트 (1일)
 *
 * 쿠폰 코드 : SEASON13GLORY
 * 쿠폰 유효 기간 : 2026.11.10(화) 23:59 (KST)까지
 *
 * - 쿠폰 유효 기간 7월 16일(목) 오전 11시 ~ 7월 23일(목) 오전 11시까지 (KST 기준)
 * - 쿠폰 유효 기간: 2026년 8월 6일(목) 점검 전까지
 *
 * - 쿠폰 보상: 300 NP (무료)        ← 보상이 번호보다 먼저 나오기도 한다
 * - 쿠폰 번호: S12RANKFIXED
 * - 등록 기간: 2026.08.19(수) 23:59 (KST)까지
 * </pre>
 * 친구 초대 보너스 쿠폰이나 자동으로 붙는 할인 쿠폰처럼 번호가 없는 것은 빠진다. 연도가 없으면 공지를 올린 날 근처의 그 날짜로 본다.
 * "23:59"처럼 59분이면 그 분이 끝날 때까지, 정각이면 그 시각까지, 시각이 없으면 그날 끝까지, "점검 전"이면 그날 정기 점검(오전 11시) 전까지.
 */
public final class EternalReturnCoupons {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    /** 정기 점검이 시작하는 시각 (서버 점검 안내: 11:00 ~ 15:00) */
    static final LocalTime MAINTENANCE = LocalTime.of(11, 0);

    private static final String LEAD = "^[-*·•▶\\s]*";
    private static final Pattern CODE = Pattern.compile(LEAD + "쿠폰\\s*(?:번호|코드)\\s*[:：]\\s*([A-Za-z0-9]{4,30})(?![A-Za-z0-9])");
    private static final Pattern VALID = Pattern.compile(LEAD + "(?:쿠폰\\s*)?(?:유효\\s*기간|사용\\s*기간|등록\\s*기간)\\s*[:：]?\\s*(\\S.{0,119})$");
    private static final Pattern REWARD = Pattern.compile(LEAD + "(?:쿠폰\\s*)?(?:리워드|보상)\\s*[:：]\\s*(\\S.{0,299})$");
    /** 보상 나누기: 괄호 밖의 "+"와 "," ("2,000"처럼 숫자 사이의 쉼표는 빼고) */
    private static final Pattern SPLIT = Pattern.compile("\\s*(?:\\+|,(?!\\d{3}(?!\\d)))\\s*(?![^()]*\\))");
    private static final Pattern FULL_DATE = Pattern.compile("(\\d{4})\\s*(?:년|\\.|-)\\s*(\\d{1,2})\\s*(?:월|\\.|-)\\s*(\\d{1,2})");
    private static final Pattern MONTH_DAY = Pattern.compile("(\\d{1,2})\\s*월\\s*(\\d{1,2})\\s*일");
    private static final Pattern SLASH_DATE = Pattern.compile("(?<![\\d.])(\\d{1,2})/(\\d{1,2})(?![\\d/])");
    private static final Pattern CLOCK = Pattern.compile("(\\d{1,2}):(\\d{2})");
    private static final Pattern KOREAN_TIME = Pattern.compile("(오전|오후|낮|밤)?\\s*(\\d{1,2})\\s*시(?:\\s*(\\d{1,2})\\s*분)?");
    /** 한 쿠폰의 줄을 찾는 범위 (번호 뒤 몇 줄, 번호 앞 몇 줄) */
    private static final int AFTER = 5;
    private static final int BEFORE = 2;

    private EternalReturnCoupons() {
    }

    /**
     * 쿠폰 하나
     *
     * @param code      쿠폰 번호 (대문자)
     * @param rewards   보상 (없으면 빈 목록)
     * @param expiresAt 이때부터 쓸 수 없다 (못 읽었으면 null)
     */
    public record Coupon(String code, List<String> rewards, Instant expiresAt) {
    }

    /** 공지 본문 줄에서 쿠폰들. postedAt은 연도가 없는 날짜를 맞추는 데 쓴다 */
    public static List<Coupon> parse(List<String> lines, Instant postedAt) {
        List<Coupon> out = new ArrayList<>();
        if (lines == null) {
            return out;
        }
        LocalDate posted = (postedAt == null ? Instant.now() : postedAt).atZone(KST).toLocalDate();
        for (int i = 0; i < lines.size(); i++) {
            Matcher code = CODE.matcher(lines.get(i));
            if (!code.find()) {
                continue;
            }
            Instant expiresAt = null;
            List<String> rewards = List.of();
            // 번호 뒤를 먼저 보고, 없으면 번호 바로 앞 몇 줄 (다른 쿠폰 번호를 넘지 않는다)
            List<String> near = new ArrayList<>();
            for (int j = i + 1; j < Math.min(lines.size(), i + 1 + AFTER) && !CODE.matcher(lines.get(j)).find(); j++) {
                near.add(lines.get(j));
            }
            for (int j = i - 1; j >= Math.max(0, i - BEFORE) && !CODE.matcher(lines.get(j)).find(); j--) {
                near.add(lines.get(j));
            }
            for (String line : near) {
                Matcher valid = VALID.matcher(line);
                Matcher reward = REWARD.matcher(line);
                if (expiresAt == null && valid.find()) {
                    expiresAt = deadline(valid.group(1), posted);
                } else if (rewards.isEmpty() && reward.find()) {
                    rewards = rewards(reward.group(1));
                }
            }
            String value = code.group(1).toUpperCase(Locale.ROOT);
            if (out.stream().noneMatch(coupon -> coupon.code().equals(value))) {
                out.add(new Coupon(value, rewards, expiresAt));
            }
        }
        return out;
    }

    /** "300 이벤트 NP (3일), XP 부스트 3일 + 연구소 데이터 박스" → 항목들 */
    static List<String> rewards(String text) {
        List<String> out = new ArrayList<>();
        for (String part : SPLIT.split(text.strip())) {
            String value = part.strip();
            if (!value.isEmpty() && out.size() < 12) {
                out.add(value.length() > 80 ? value.substring(0, 80) + "…" : value);
            }
        }
        return out;
    }

    /** 유효 기간 글에서 끝나는 때 ("A ~ B까지"면 B). 못 읽으면 null */
    static Instant deadline(String text, LocalDate posted) {
        if (text == null) {
            return null;
        }
        String value = text.contains("~") ? text.substring(text.lastIndexOf('~') + 1) : text;
        LocalDate date = null;
        int end = -1;
        Matcher full = FULL_DATE.matcher(value);
        Matcher monthDay = MONTH_DAY.matcher(value);
        Matcher slash = SLASH_DATE.matcher(value);
        try {
            if (full.find()) {
                date = LocalDate.of(Integer.parseInt(full.group(1)), Integer.parseInt(full.group(2)), Integer.parseInt(full.group(3)));
                end = full.end();
            } else if (monthDay.find()) {
                date = near(posted, Integer.parseInt(monthDay.group(1)), Integer.parseInt(monthDay.group(2)));
                end = monthDay.end();
            } else if (slash.find()) {
                date = near(posted, Integer.parseInt(slash.group(1)), Integer.parseInt(slash.group(2)));
                end = slash.end();
            }
        } catch (DateTimeException | NumberFormatException e) {
            return null;
        }
        if (date == null) {
            return null;
        }
        String rest = value.substring(end);
        Matcher clock = CLOCK.matcher(rest);
        if (clock.find()) {
            return at(date, Integer.parseInt(clock.group(1)), Integer.parseInt(clock.group(2)));
        }
        Matcher korean = KOREAN_TIME.matcher(rest);
        if (korean.find()) {
            int hour = Integer.parseInt(korean.group(2));
            String meridiem = korean.group(1);
            if (meridiem != null) {
                hour = switch (meridiem) {
                    case "오후", "밤" -> hour < 12 ? hour + 12 : hour;
                    case "낮" -> hour < 7 ? hour + 12 : hour;
                    default -> hour == 12 ? 0 : hour;
                };
            }
            return at(date, hour, korean.group(3) == null ? 0 : Integer.parseInt(korean.group(3)));
        }
        if (rest.contains("점검")) {
            return LocalDateTime.of(date, MAINTENANCE).atZone(KST).toInstant();
        }
        return date.plusDays(1).atStartOfDay(KST).toInstant();
    }

    /** 그 시각까지. 59분이면 그 분이 끝날 때까지 */
    private static Instant at(LocalDate date, int hour, int minute) {
        if (hour > 24 || minute > 59 || (hour == 24 && minute > 0)) {
            return null;
        }
        LocalDateTime time = hour == 24 ? date.plusDays(1).atStartOfDay() : LocalDateTime.of(date, LocalTime.of(hour, minute));
        return (minute == 59 ? time.plusMinutes(1) : time).atZone(KST).toInstant();
    }

    /** 연도가 없는 날짜: 공지를 올린 날 근처 (연말 공지의 "1월 5일"은 다음 해, 연초 공지의 "12월 30일"은 지난해) */
    static LocalDate near(LocalDate posted, int month, int day) {
        LocalDate same = LocalDate.of(posted.getYear(), month, day);
        if (same.isBefore(posted.minusMonths(6))) {
            return same.plusYears(1);
        }
        if (same.isAfter(posted.plusMonths(6))) {
            return same.minusYears(1);
        }
        return same;
    }
}
