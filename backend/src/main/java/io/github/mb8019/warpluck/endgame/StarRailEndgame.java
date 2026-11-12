package io.github.mb8019.warpluck.endgame;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 스타레일 버전 업데이트 안내(HoYoLAB 공식 공지)에서 고난이도 콘텐츠 기수를 읽는다. 공지에는 이렇게 적혀 있다:
 * <pre>
 * 종말의 환영•항법과 어둠
 * 2026/11/16 04:00 ~ 2026/12/28 03:59 (서버 시간)
 * 혼돈의 기억•내세로의 도하
 * 4.6 버전 업데이트 후 ~ 2026/11/02 03:59 (서버 시간)
 * 혼돈의 기억•폭풍 소탕
 * 2026/08/17 04:00 (서버 시간) ~ 2026/09/28 07:00 (한국 시간)
 * </pre>
 * 서버 시간은 아시아 서버(UTC+8)다. "버전 업데이트 후"로 시작하는 기수는 공지가 올라온 때(업데이트가 끝난 때)부터로 본다.
 */
final class StarRailEndgame {

    static final Map<String, String> MODES = Map.of("혼돈의 기억", "moc", "허구 이야기", "pf", "종말의 환영", "as");
    /** "4.7 버전 「지금, 뭇별을 웃음으로」 버전 업데이트 안내" (차분화 우주 업데이트 안내 같은 다른 공지는 빼고) */
    private static final Pattern UPDATE_NOTICE = Pattern.compile("^\\s*\\d{1,2}\\.\\d{1,2}\\s*버전\\s*「[^」]{1,40}」\\s*버전\\s*업데이트\\s*안내\\s*$");
    private static final Pattern SEASON = Pattern.compile("^(혼돈의 기억|허구 이야기|종말의 환영)\\s*[•·・]\\s*(\\S.{0,29})$");
    private static final Pattern WHEN = Pattern.compile("(\\d{4})/(\\d{1,2})/(\\d{1,2})\\s+(\\d{1,2}):(\\d{2})(?:\\s*\\((서버 시간|한국 시간)\\))?");
    private static final Pattern ZONE = Pattern.compile("\\((서버 시간|한국 시간)\\)\\s*$");
    private static final Pattern AFTER_UPDATE = Pattern.compile("버전\\s*업데이트\\s*(?:후|이후)");
    private static final ZoneOffset SERVER = ZoneOffset.ofHours(8);
    private static final ZoneOffset KOREA = ZoneOffset.ofHours(9);
    private static final Pattern BREAK = Pattern.compile("(?i)<br\\s*/?>|</(?:p|div|li|h\\d|tr)>");
    private static final Pattern TAG = Pattern.compile("<[^>]*>");

    private StarRailEndgame() {
    }

    static boolean isUpdateNotice(String subject) {
        return subject != null && UPDATE_NOTICE.matcher(subject).matches();
    }

    /** 공지 본문(HTML)의 기수. postedAt은 "버전 업데이트 후"의 시작으로 쓴다 */
    static List<EndgameSchedule.Season> seasons(String html, Instant postedAt) {
        List<String> lines = lines(html);
        List<EndgameSchedule.Season> out = new ArrayList<>();
        for (int i = 0; i < lines.size() - 1; i++) {
            Matcher season = SEASON.matcher(lines.get(i));
            if (!season.matches()) {
                continue;
            }
            Instant[] period = period(lines.get(i + 1), postedAt);
            if (period == null || !period[0].isBefore(period[1])) {
                continue;
            }
            String title = season.group(1);
            out.add(new EndgameSchedule.Season(MODES.get(title), title, season.group(2).strip(), period[0], period[1]));
        }
        return out;
    }

    /** HTML을 줄로 (빈 줄은 뺀다) */
    static List<String> lines(String html) {
        if (html == null) {
            return List.of();
        }
        String text = TAG.matcher(BREAK.matcher(html).replaceAll("\n")).replaceAll("");
        text = text.replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'")
                .replace("&amp;", "&");
        List<String> out = new ArrayList<>();
        for (String line : text.split("\n")) {
            String value = line.replaceAll("[\\s\\u00a0]+", " ").strip();
            if (!value.isEmpty()) {
                out.add(value);
            }
        }
        return out;
    }

    /** "시작 ~ 끝" 한 줄. 끝이 "03:59"처럼 59분이면 그 분이 끝나는 때까지로 본다. 모르는 모양이면 null */
    static Instant[] period(String line, Instant postedAt) {
        int tilde = line.indexOf('~');
        if (tilde < 0) {
            return null;
        }
        Matcher trailing = ZONE.matcher(line);
        String lineZone = trailing.find() ? trailing.group(1) : "서버 시간";
        String left = line.substring(0, tilde);
        String right = line.substring(tilde + 1);
        Instant start;
        Matcher from = WHEN.matcher(left);
        if (from.find()) {
            start = instant(from, lineZone);
        } else if (AFTER_UPDATE.matcher(left).find() && postedAt != null) {
            start = postedAt;
        } else {
            return null;
        }
        Matcher to = WHEN.matcher(right);
        if (!to.find()) {
            return null;
        }
        Instant end = instant(to, lineZone);
        if (start == null || end == null) {
            return null;
        }
        if (to.group(5).equals("59")) {
            end = end.plusSeconds(60);
        }
        return new Instant[] {start, end};
    }

    private static Instant instant(Matcher when, String lineZone) {
        String zone = when.group(6) != null ? when.group(6) : lineZone;
        try {
            LocalDateTime local = LocalDateTime.of(Integer.parseInt(when.group(1)), Integer.parseInt(when.group(2)), Integer.parseInt(when.group(3)),
                    Integer.parseInt(when.group(4)), Integer.parseInt(when.group(5)));
            return local.toInstant("한국 시간".equals(zone) ? KOREA : SERVER);
        } catch (DateTimeException | NumberFormatException e) {
            return null;
        }
    }
}
