package io.github.mb8019.warpluck.limbus;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.mb8019.warpluck.notify.YoutubeFeed;

/**
 * 공식 유튜브 영상 설명에 적힌 일정. 신규 인격 영상은 이렇게 시작한다:
 * <pre>
 * 2026.10.29 (KST) 신규 인격 특정 추출
 * [000] 오트쿠튀르::르루주 바느질의 왕 히스클리프
 * [000] 오트쿠튀르::르누아르 3F 방송실 홍루
 * </pre>
 * PV·티저는 "Season 8 - PUNCTUM" 다음 줄에 "2026.09.17 (KST)"가 있다. 추출이 끝나는 때는 "9월 17일(목) 06시(KST)까지"로 적기도 한다.
 */
final class VideoSchedule {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final int MAX_NAMES = 12;
    static final int MAX_TEXT = 120;
    private static final Pattern DATE_LINE = Pattern.compile("^(\\d{4})\\.(\\d{1,2})\\.(\\d{1,2})\\s*\\(KST\\)\\s*(.*)$");
    private static final Pattern NAME_LINE = Pattern.compile("^\\[(000|00|0|ZAYIN|TETH|HE|WAW|ALEPH)]\\s*(\\S.*)$");
    private static final Pattern UNTIL = Pattern.compile("(\\d{1,2})월\\s*(\\d{1,2})일\\s*(?:\\([^)]{0,4}\\))?\\s*(\\d{1,2})시\\s*(?:\\(KST\\))?\\s*까지");

    private VideoSchedule() {
    }

    /**
     * 영상 설명에서 읽은 일정 하나
     *
     * @param kind      identity, ego, extraction, walpurgis, season
     * @param walpurgis 설명에 발푸르기스의 밤이 나오는지
     */
    record Entry(LocalDate date, Instant until, String kind, String title, List<String> names, String url, boolean walpurgis) {
    }

    /** 날짜 줄이 없는 영상(OST 등)이면 비어 있다 */
    static Optional<Entry> parse(YoutubeFeed.Video video) {
        String description = video.description() == null ? "" : video.description();
        List<String> lines = description.lines().map(String::strip).toList();
        for (int i = 0; i < lines.size(); i++) {
            Matcher date = DATE_LINE.matcher(lines.get(i));
            if (!date.matches()) {
                continue;
            }
            LocalDate day;
            try {
                day = LocalDate.of(Integer.parseInt(date.group(1)), Integer.parseInt(date.group(2)), Integer.parseInt(date.group(3)));
            } catch (DateTimeException | NumberFormatException e) {
                return Optional.empty();
            }
            boolean walpurgis = mentionsWalpurgis(video.title()) || mentionsWalpurgis(description);
            String rest = cut(date.group(4));
            List<String> names = new ArrayList<>();
            // 날짜 줄 바로 아래에 이어지는 "[등급] 이름" 줄만 이번 추출의 이름이다 (아래쪽의 환상 해석 목록 등은 빼고)
            for (int j = i + 1; j < lines.size() && names.size() < MAX_NAMES; j++) {
                Matcher name = NAME_LINE.matcher(lines.get(j));
                if (!name.matches()) {
                    break;
                }
                names.add(cut("[" + name.group(1) + "] " + name.group(2)));
            }
            String kind;
            String title;
            if (!rest.isEmpty()) {
                kind = walpurgis && rest.contains("발푸르기스") ? "walpurgis"
                        : rest.contains("인격") ? "identity" : rest.contains("E.G.O") ? "ego" : byGrade(names);
                title = rest;
            } else {
                // PV·티저: 날짜 줄 바로 위의 이름 ("Season 8 - PUNCTUM")
                String above = i > 0 ? cut(lines.get(i - 1)) : "";
                kind = walpurgis ? "walpurgis" : "season";
                title = above.isEmpty() || above.equalsIgnoreCase("Limbus Company") ? cut(video.title()) : above;
            }
            return Optional.of(new Entry(day, until(description, day), kind, title, List.copyOf(names), video.url(), walpurgis));
        }
        return Optional.empty();
    }

    /** "신규 특정 추출"처럼 종류가 없으면 이름의 등급으로 본다 ([000]은 인격, [TETH]는 E.G.O) */
    private static String byGrade(List<String> names) {
        if (!names.isEmpty() && names.stream().allMatch(name -> name.matches("\\[0{1,3}].*"))) {
            return "identity";
        }
        if (!names.isEmpty() && names.stream().noneMatch(name -> name.matches("\\[0{1,3}].*"))) {
            return "ego";
        }
        return "extraction";
    }

    static boolean mentionsWalpurgis(String text) {
        return text != null && (text.contains("발푸르기스") || text.toLowerCase(Locale.ROOT).contains("walpurgis"));
    }

    /** "9월 17일(목) 06시(KST)까지" → 그 시각. 시작일보다 앞 달이면 다음 해로 본다. 없으면 null */
    static Instant until(String description, LocalDate start) {
        Matcher matcher = UNTIL.matcher(description);
        if (!matcher.find()) {
            return null;
        }
        try {
            int month = Integer.parseInt(matcher.group(1));
            int year = month < start.getMonthValue() ? start.getYear() + 1 : start.getYear();
            int hour = Integer.parseInt(matcher.group(3));
            LocalDateTime at = LocalDateTime.of(year, month, Integer.parseInt(matcher.group(2)), hour == 24 ? 0 : hour, 0);
            return (hour == 24 ? at.plusDays(1) : at).atZone(KST).toInstant();
        } catch (DateTimeException | NumberFormatException e) {
            return null;
        }
    }

    private static String cut(String text) {
        String t = text.replaceAll("\\s+", " ").strip();
        return t.length() > MAX_TEXT ? t.substring(0, MAX_TEXT) + "…" : t;
    }
}
