package io.github.mb8019.warpluck.income;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.web.util.HtmlUtils;

/**
 * 명조 공식 사이트(한국어)의 버전 업데이트 내용 안내에서 버전 기간과 글로 적힌 보상을 읽는다. 공지에는 이렇게 적혀 있다 (시각은 한국 시간):
 * <pre>
 * 「아득한 꿈속, 잔잔히 스러진 백합」 3.8 버전 업데이트 내용 안내
 * ✦점검 시간: 2026년 11월 12일 05:00 ~ 2026년 11월 12일 12:00
 * ✦점검 보상: 별의 소리*300, 결정 용제*2
 * ✦문제 수정 보상: 별의 소리*300
 * [일부 이벤트의 종료 시간 안내]
 * 현재 오픈 중인 다음 이벤트는 3.8 버전 종료 시 함께 종료될 예정이오니, …
 * ✦[종말 매트릭스] 제2주기 「위험한 경지의 강습」 종료 시간: 2026년 12월 22일 04:59
 * [버전 내용 안내]
 * …
 * [옛 꿈의 선물] 7일 출석 이벤트
 * ✦이벤트 기간: 3.8 버전 업데이트 후 ~ 2026년 12월 21일 04:59
 * </pre>
 * 버전이 끝나는 때는 따로 적혀 있지 않다. "버전 종료 시 함께 종료"되는 것의 종료 시간이 있으면 그 바로 뒤(04:59 → 05:00)로 보고,
 * 없으면 7일 출석 이벤트가 끝나는 다음 날로 어림한다 (지난 버전들에서 출석 이벤트는 다음 버전 점검 하루 전 새벽에 끝났다).
 * 이벤트마다의 별의 소리는 글로 적혀 있지 않아서 여기서는 읽지 못한다.
 */
final class WuwaVersionNotice {

    private static final ZoneOffset KST = ZoneOffset.ofHours(9);
    private static final Pattern TITLE = Pattern.compile("「([^」]{1,60})」\\s*(\\d{1,2})\\.(\\d{1,2})\\s*버전\\s*(?:업데이트\\s*)?내용\\s*안내");
    private static final Pattern TIME = Pattern.compile("(\\d{4})년\\s*(\\d{1,2})월\\s*(\\d{1,2})일\\s*(\\d{1,2}):(\\d{2})");
    private static final Pattern MAINTENANCE = Pattern.compile("점검\\s*시간\\s*[:：]");
    private static final Pattern REWARD = Pattern.compile("(점검\\s*보상|문제\\s*수정\\s*보상)\\s*[:：][^\\n]*?별의\\s*소리\\s*[*×xX]\\s*(\\d{1,6})");
    private static final Pattern ENDS_WITH_VERSION = Pattern.compile("버전\\s*종료\\s*시\\s*함께\\s*종료");
    private static final Pattern END_TIME = Pattern.compile("종료\\s*시간\\s*[:：]");
    /** 대괄호 제목 줄 ("[버전 내용 안내]") */
    private static final Pattern SECTION = Pattern.compile("^\\s*[\\[【][^\\]】]{1,60}[\\]】]\\s*$");
    /** "버전 종료 시 함께 종료" 안내 아래 이 줄 안의 종료 시간만 본다 */
    private static final int ENDING_LINES = 12;
    /** "✦이벤트 기간: … ~ …" (설명 글의 "이벤트 기간 동안"과 가른다) */
    private static final Pattern EVENT_PERIOD = Pattern.compile("이벤트\\s*기간\\s*[:：]");
    private static final Pattern ATTENDANCE = Pattern.compile("7일\\s*출석\\s*이벤트");
    /** 출석 이벤트 제목 아래 이 줄 안에 "이벤트 기간"이 있어야 그 이벤트의 기간으로 본다 */
    private static final int PERIOD_LOOKAHEAD = 3;
    /** 터무니없는 값은 읽지 않는다 */
    private static final int MAX_AMOUNT = 5_000;
    /** 이보다 긴 줄·본문은 읽지 않는다 */
    private static final int MAX_LINE = 2_000;
    private static final int MAX_HTML = 2_000_000;
    private static final Duration SHORTEST = Duration.ofDays(20);
    private static final Duration LONGEST = Duration.ofDays(70);

    private WuwaVersionNotice() {
    }

    /** 제목이 버전 업데이트 내용 안내면 버전 번호(3.8 → 308), 아니면 -1 */
    static int version(String title) {
        Matcher matcher = title == null ? null : TITLE.matcher(title);
        return matcher != null && matcher.find() ? Integer.parseInt(matcher.group(2)) * 100 + Integer.parseInt(matcher.group(3)) : -1;
    }

    /** 제목과 본문(HTML)에서 읽는다. 제목이 버전 업데이트 내용 안내가 아니거나 점검 시각이 없으면 null */
    static GameVersion read(String title, String html) {
        Matcher subject = title == null ? null : TITLE.matcher(title);
        if (subject == null || !subject.find() || html == null || html.length() > MAX_HTML) {
            return null;
        }
        int major = Integer.parseInt(subject.group(2));
        int minor = Integer.parseInt(subject.group(3));
        List<String> lines = lines(html);
        Instant start = null;
        Instant stated = null;
        Instant attendance = null;
        int endingUntil = -1;
        List<GameVersion.Reward> rewards = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (start == null && MAINTENANCE.matcher(line).find()) {
                start = firstTime(line);
            }
            Matcher reward = REWARD.matcher(line);
            while (line.length() <= MAX_LINE && reward.find()) {
                int amount = Integer.parseInt(reward.group(2));
                String label = reward.group(1).replaceAll("\\s+", " ");
                // 같은 보상이 뒤에서 다시 적혀도 한 번만 센다
                if (amount > 0 && amount <= MAX_AMOUNT && rewards.stream().noneMatch(seen -> seen.label().equals(label))) {
                    rewards.add(new GameVersion.Reward(label, amount));
                }
            }
            if (SECTION.matcher(line).matches()) {
                endingUntil = -1;
            }
            if (ENDS_WITH_VERSION.matcher(line).find()) {
                endingUntil = i + ENDING_LINES;
            } else if (i <= endingUntil && END_TIME.matcher(line).find()) {
                Instant time = lastTime(line);
                if (time != null && (stated == null || time.isAfter(stated))) {
                    stated = time;
                }
            }
            if (attendance == null && ATTENDANCE.matcher(line).find()) {
                for (int next = i + 1; next <= i + PERIOD_LOOKAHEAD && next < lines.size(); next++) {
                    if (EVENT_PERIOD.matcher(lines.get(next)).find()) {
                        attendance = lastTime(lines.get(next));
                        break;
                    }
                }
            }
        }
        if (start == null) {
            return null;
        }
        Instant end = null;
        boolean estimated = false;
        if (plausible(start, stated)) {
            end = roundUp(stated);
        } else if (plausible(start, attendance)) {
            end = roundUp(attendance).plus(Duration.ofDays(1));
            estimated = true;
        }
        return new GameVersion(major * 100 + minor, major + "." + minor, subject.group(1).strip(), start, end, estimated, List.copyOf(rewards));
    }

    private static boolean plausible(Instant start, Instant end) {
        return end != null && end.isAfter(start.plus(SHORTEST)) && end.isBefore(start.plus(LONGEST));
    }

    /** "04:59"로 끝난다고 적힌 것은 05:00에 끝나는 것이다 */
    private static Instant roundUp(Instant time) {
        return time.atOffset(KST).getMinute() == 59 ? time.plus(Duration.ofMinutes(1)) : time;
    }

    private static Instant firstTime(String line) {
        Matcher matcher = TIME.matcher(line);
        return matcher.find() ? time(matcher) : null;
    }

    private static Instant lastTime(String line) {
        Matcher matcher = TIME.matcher(line);
        Instant out = null;
        while (matcher.find()) {
            Instant time = time(matcher);
            out = time == null ? out : time;
        }
        return out;
    }

    private static Instant time(Matcher matcher) {
        try {
            return LocalDateTime.of(Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2)), Integer.parseInt(matcher.group(3)),
                    Integer.parseInt(matcher.group(4)), Integer.parseInt(matcher.group(5))).toInstant(KST);
        } catch (DateTimeException e) {
            return null;
        }
    }

    /** HTML을 줄로 (문단·줄바꿈 꼬리표에서 끊고 나머지 꼬리표는 지운다) */
    static List<String> lines(String html) {
        String text = html.replaceAll("(?i)<(br|/p|/div|/li|/h\\d|/tr)\\b[^>]{0,2000}>", "\n").replaceAll("<[^>]{0,2000}>", "");
        List<String> out = new ArrayList<>();
        for (String line : HtmlUtils.htmlUnescape(text).split("\n")) {
            String clean = line.replace(' ', ' ').strip();
            if (!clean.isEmpty()) {
                out.add(clean);
            }
        }
        return out;
    }
}
