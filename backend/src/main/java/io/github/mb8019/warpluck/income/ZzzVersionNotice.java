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

/**
 * 젠레스 존 제로 버전 업데이트 공지(HoYoLAB 공식 공지)에서 버전 기간과 글로 적힌 보상을 읽는다. 공지에는 이렇게 적혀 있다:
 * <pre>
 * [업데이트 시작 시간]
 * 2026/12/02 07:00(KST)
 * [보상 설명]
 * • 서버 점검 업데이트 보상
 * 보상 내용: 폴리크롬x300
 * ※수령 기간은 3.4 버전 종료 전까지이며, 3.4 버전 종료 시각은 2027/01/13 07:00(KST)입니다.
 * • 문제 수정 보상
 * 보상 내용: 폴리크롬x300
 * </pre>
 * 이벤트마다의 폴리크롬은 글로 없어서 여기서는 읽지 못한다.
 */
final class ZzzVersionNotice implements HoyoNoticeService.Reader {

    /** "3.4 버전 「긴 나날의 끝자락」 업데이트 공지" (사전 다운로드 알림과 "발견한 문제" 글은 아니다) */
    private static final Pattern SUBJECT = Pattern.compile("^(\\d{1,2})\\.(\\d{1,2})\\s*버전\\s*「([^」]{1,40})」\\s*업데이트\\s*공지$");
    /** "2026/12/02 07:00(KST)" */
    private static final Pattern TIME = Pattern.compile("(\\d{4})/(\\d{1,2})/(\\d{1,2})\\s+(\\d{1,2}):(\\d{2})\\s*\\(KST\\)");
    private static final Pattern START_HEADING = Pattern.compile("업데이트\\s*시작\\s*시간");
    private static final Pattern END = Pattern.compile("버전\\s*종료\\s*시각");
    private static final Pattern REWARD_LABEL = Pattern.compile("^[•·\\-\\s]*(서버\\s*점검\\s*업데이트\\s*보상|문제\\s*수정\\s*보상)\\s*$");
    private static final Pattern REWARD = Pattern.compile("^\\s*보상\\s*내용\\s*[:：]\\s*폴리크롬\\s*[*×xX]\\s*(\\d{1,6})");
    private static final ZoneOffset KST = ZoneOffset.ofHours(9);
    private static final Duration SHORTEST = Duration.ofDays(20);
    private static final Duration LONGEST = Duration.ofDays(70);
    private static final int MAX_AMOUNT = 5_000;
    private static final int MAX_LINE = 2_000;
    private static final int MAX_HTML = 2_000_000;
    /** 제목 줄 아래 몇 줄 안에서 값을 찾는다 */
    private static final int LOOKAHEAD = 3;

    @Override
    public int updateVersion(String subject) {
        Matcher matcher = subject == null ? null : SUBJECT.matcher(subject.replace('\u00a0', ' ').strip());
        return matcher != null && matcher.matches() ? Integer.parseInt(matcher.group(1)) * 100 + Integer.parseInt(matcher.group(2)) : -1;
    }

    /** 끝나는 때가 공지에 적혀 있어서 점검 예고는 보지 않는다 */
    @Override
    public int previewVersion(String subject) {
        return -1;
    }

    @Override
    public Instant previewStart(String html) {
        return null;
    }

    @Override
    public GameVersion read(String subject, String html, Instant postedAt) {
        int number = updateVersion(subject);
        if (number < 0 || html == null || html.length() > MAX_HTML || postedAt == null) {
            return null;
        }
        List<String> lines = WuwaVersionNotice.lines(html);
        Instant start = null;
        Instant end = null;
        List<GameVersion.Reward> rewards = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.length() > MAX_LINE) {
                continue;
            }
            if (start == null && START_HEADING.matcher(line).find()) {
                for (int next = i; next <= i + LOOKAHEAD && next < lines.size() && start == null; next++) {
                    start = lines.get(next).length() <= MAX_LINE ? firstTime(lines.get(next), 0) : null;
                }
            }
            Matcher ends = END.matcher(line);
            if (end == null && ends.find()) {
                end = firstTime(line, ends.end());
            }
            Matcher label = REWARD_LABEL.matcher(line);
            if (label.find()) {
                String name = label.group(1).replaceAll("\\s+", " ");
                for (int next = i + 1; next <= i + LOOKAHEAD && next < lines.size(); next++) {
                    Matcher reward = lines.get(next).length() <= MAX_LINE ? REWARD.matcher(lines.get(next)) : null;
                    if (reward != null && reward.find()) {
                        int amount = Integer.parseInt(reward.group(1));
                        if (amount > 0 && amount <= MAX_AMOUNT && rewards.stream().noneMatch(seen -> seen.label().equals(name))) {
                            rewards.add(new GameVersion.Reward(name, amount));
                        }
                        break;
                    }
                }
            }
        }
        // 공지는 점검이 시작할 즈음 올라온다: 올라온 때와 동떨어진 시각이 읽혔으면 믿지 않는다
        if (start == null || start.isAfter(postedAt.plusSeconds(3 * 86_400)) || start.isBefore(postedAt.minusSeconds(3 * 86_400))) {
            return null;
        }
        // 끝나는 때가 터무니없으면 모르는 것으로 둔다 (6주로 어림한다)
        if (end != null && (end.isBefore(start.plus(SHORTEST)) || end.isAfter(start.plus(LONGEST)))) {
            end = null;
        }
        Matcher name = SUBJECT.matcher(subject.replace('\u00a0', ' ').strip());
        return new GameVersion(number, number / 100 + "." + number % 100, name.matches() ? name.group(3).strip() : "", start, end, false,
                List.copyOf(rewards));
    }

    private static Instant firstTime(String line, int from) {
        Matcher time = TIME.matcher(line);
        if (!time.find(from)) {
            return null;
        }
        try {
            return LocalDateTime.of(Integer.parseInt(time.group(1)), Integer.parseInt(time.group(2)), Integer.parseInt(time.group(3)),
                    Integer.parseInt(time.group(4)), Integer.parseInt(time.group(5))).toInstant(KST);
        } catch (DateTimeException e) {
            return null;
        }
    }
}
