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

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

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
 * <p>
 * 이상 중재는 날짜 없이 "이번 회차 테마: 「이상 중재•히든 스테이지」"만 적혀 있고 버전마다 바뀐다. 그 버전의 공지가 올라온 때부터
 * 다음 버전까지로 본다(끝은 서비스가 정한다). 다음 버전 날짜는 "4.8 버전 업데이트 점검 예고"의 점검 시각에서 읽는다.
 */
final class StarRailEndgame {

    static final Map<String, String> MODES = Map.of("혼돈의 기억", "moc", "허구 이야기", "pf", "종말의 환영", "as");
    /** 이상 중재 (버전마다) */
    static final String ARBITRATION = "aa";
    static final String ARBITRATION_TITLE = "이상 중재";
    /** "4.7 버전 「지금, 뭇별을 웃음으로」 버전 업데이트 안내" (차분화 우주 업데이트 안내 같은 다른 공지는 빼고) */
    private static final Pattern UPDATE_NOTICE = Pattern.compile("^\\s*\\d{1,2}\\.\\d{1,2}\\s*버전\\s*「[^」]{1,40}」\\s*버전\\s*업데이트\\s*안내\\s*$");
    /** "4.8 버전 업데이트 점검 예고" */
    private static final Pattern MAINTENANCE_NOTICE = Pattern.compile("^\\s*\\d{1,2}\\.\\d{1,2}\\s*버전\\s*업데이트\\s*점검\\s*예고\\s*$");
    private static final Pattern VERSION = Pattern.compile("^\\s*(\\d{1,2})\\.(\\d{1,2})\\s*버전");
    /** "이번 회차 테마: 「이상 중재•히든 스테이지」" */
    private static final Pattern THEME = Pattern.compile("^이번\\s*회차\\s*테마\\s*[:：]\\s*「?\\s*이상\\s*중재\\s*[•·・]\\s*([^」]{1,30}?)\\s*」?\\s*$");
    /** "2026/11/11 07:00 (한국 시간)에 버전 업데이트 점검을 진행할 예정" (사전 다운로드 시각은 빼고) */
    private static final Pattern MAINTENANCE_AT = Pattern.compile(
            "(\\d{4})/(\\d{1,2})/(\\d{1,2})\\s+(\\d{1,2}):(\\d{2})(?:\\s*\\((서버 시간|한국 시간)\\))?\\s*에\\s*(?:버전\\s*업데이트\\s*)?점검");
    /** "▌ 업데이트 시간" 아래 "2026/11/11 07:00 (한국 시간)에 시작되며" */
    private static final Pattern MAINTENANCE_STARTS = Pattern.compile(
            "업데이트\\s*시간\\s*\\n\\s*(\\d{4})/(\\d{1,2})/(\\d{1,2})\\s+(\\d{1,2}):(\\d{2})(?:\\s*\\((서버 시간|한국 시간)\\))?\\s*에\\s*시작");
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

    static boolean isMaintenanceNotice(String subject) {
        return subject != null && MAINTENANCE_NOTICE.matcher(subject).matches();
    }

    /** 제목의 버전 ("4.7 버전 …" → 407). 모르면 -1 */
    static int version(String subject) {
        Matcher matcher = subject == null ? null : VERSION.matcher(subject);
        if (matcher == null || !matcher.find()) {
            return -1;
        }
        return Integer.parseInt(matcher.group(1)) * 100 + Integer.parseInt(matcher.group(2));
    }

    /** 점검 예고 본문(글자)에서 버전 업데이트 점검이 시작하는 때. 못 찾으면 null */
    static Instant maintenanceStart(String text) {
        if (text == null) {
            return null;
        }
        for (Pattern pattern : List.of(MAINTENANCE_AT, MAINTENANCE_STARTS)) {
            Matcher matcher = pattern.matcher(text);
            if (matcher.find()) {
                return instant(matcher, "서버 시간");
            }
        }
        return null;
    }

    /** HoYoLAB 글의 structured_content(Quill delta JSON)에서 글자만 (그림 등은 뺀다). 못 읽으면 빈 글 */
    static String deltaText(String json) {
        if (json == null || json.isBlank()) {
            return "";
        }
        try {
            JsonNode ops = JsonMapper.shared().readTree(json);
            StringBuilder out = new StringBuilder();
            for (JsonNode op : ops) {
                if (op.path("insert").isString()) {
                    out.append(op.path("insert").asString(""));
                }
            }
            return out.toString();
        } catch (JacksonException e) {
            return "";
        }
    }

    /** 공지 본문(HTML)의 기수. postedAt은 "버전 업데이트 후"의 시작과 이상 중재의 시작으로 쓴다 (이상 중재의 끝은 null) */
    static List<EndgameSchedule.Season> seasons(String html, Instant postedAt) {
        List<String> lines = lines(html);
        List<EndgameSchedule.Season> out = new ArrayList<>();
        boolean theme = false;
        for (int i = 0; i < lines.size(); i++) {
            Matcher arbitration = THEME.matcher(lines.get(i));
            if (!theme && postedAt != null && arbitration.matches()) {
                theme = true;
                out.add(new EndgameSchedule.Season(ARBITRATION, ARBITRATION_TITLE, arbitration.group(1).strip(), postedAt, null));
                continue;
            }
            if (i == lines.size() - 1) {
                break;
            }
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
