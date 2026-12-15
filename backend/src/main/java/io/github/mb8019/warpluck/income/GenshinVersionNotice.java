package io.github.mb8019.warpluck.income;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 원신 버전 업데이트 안내와 업데이트 점검 예고(HoYoLAB 공식 공지)에서 버전이 시작하는 때와 글로 적힌 보상을 읽는다. 공지에는 이렇게 적혀 있다:
 * <pre>
 * 〓보상 내용〓
 * 서버 점검 업데이트 보상: 원석x300 (서버 점검 시간당 원석x60 보상)
 * 문제 수정 보상: 원석x300 (자세한 내용은 보상 우편을 참고해 주세요)
 * 〓업데이트 시간〓
 * 2026/11/04 06:00 (UTC+8) 시작, 예상 소요 시간: 5시간
 * </pre>
 * 버전이 끝나는 때는 따로 없다: 다음 버전의 점검 예고("2026/12/16 06:00 (UTC+8)에 점검 및 버전 업데이트가 진행될 예정입니다")가 올라오면 그때다.
 * 이벤트마다의 원석은 글로 없어서 여기서는 읽지 못한다.
 */
final class GenshinVersionNotice implements HoyoNoticeService.Reader {

    /** "7.2 버전 「종말의 서막」 업데이트 안내", "「죽음의 진혼곡」 7.1 버전 업데이트 안내" */
    private static final Pattern VERSION = Pattern.compile("(?<![\\d.])(\\d{1,2})\\.(\\d{1,2})\\s*버전");
    private static final Pattern UPDATE = Pattern.compile("업데이트\\s*안내\\s*$");
    private static final Pattern PREVIEW = Pattern.compile("업데이트\\s*점검\\s*예고\\s*$");
    private static final Pattern NAME = Pattern.compile("「([^」]{1,40})」");
    /** "2026/11/04 06:00 (UTC+8)" */
    private static final Pattern TIME = Pattern.compile("(\\d{4})/(\\d{1,2})/(\\d{1,2})\\s+(\\d{1,2}):(\\d{2})\\s*\\(UTC\\+8\\)");
    private static final Pattern STARTS = Pattern.compile("\\(UTC\\+8\\)\\s*(시작|에\\s*점검)");
    private static final Pattern REWARD = Pattern.compile("^\\s*(서버\\s*점검\\s*업데이트\\s*보상|문제\\s*수정\\s*보상)\\s*[:：]\\s*원석\\s*[*×xX]\\s*(\\d{1,6})");
    private static final int MAX_AMOUNT = 5_000;
    private static final int MAX_LINE = 2_000;
    private static final int MAX_HTML = 2_000_000;

    @Override
    public int updateVersion(String subject) {
        return subject != null && UPDATE.matcher(subject.strip()).find() && !subject.contains("오류") ? version(subject) : -1;
    }

    @Override
    public int previewVersion(String subject) {
        return subject != null && PREVIEW.matcher(subject.strip()).find() ? version(subject) : -1;
    }

    private static int version(String subject) {
        Matcher matcher = VERSION.matcher(subject);
        return matcher.find() ? Integer.parseInt(matcher.group(1)) * 100 + Integer.parseInt(matcher.group(2)) : -1;
    }

    @Override
    public GameVersion read(String subject, String html, Instant postedAt) {
        int number = updateVersion(subject);
        if (number < 0 || html == null || html.length() > MAX_HTML || postedAt == null) {
            return null;
        }
        List<String> lines = WuwaVersionNotice.lines(html);
        Instant start = start(lines);
        // 안내는 점검이 시작한 뒤에 올라온다: 올라온 때와 동떨어진 시각이 읽혔으면 믿지 않는다
        if (start == null || start.isAfter(postedAt.plusSeconds(86_400)) || start.isBefore(postedAt.minusSeconds(3 * 86_400))) {
            return null;
        }
        List<GameVersion.Reward> rewards = new ArrayList<>();
        for (String line : lines) {
            Matcher reward = line.length() <= MAX_LINE ? REWARD.matcher(line) : null;
            if (reward != null && reward.find()) {
                int amount = Integer.parseInt(reward.group(2));
                String label = reward.group(1).replaceAll("\\s+", " ");
                if (amount > 0 && amount <= MAX_AMOUNT && rewards.stream().noneMatch(seen -> seen.label().equals(label))) {
                    rewards.add(new GameVersion.Reward(label, amount));
                }
            }
        }
        Matcher name = NAME.matcher(subject);
        return new GameVersion(number, number / 100 + "." + number % 100, name.find() ? name.group(1).strip() : "", start, null, false,
                List.copyOf(rewards));
    }

    @Override
    public Instant previewStart(String html) {
        return html == null || html.length() > MAX_HTML ? null : start(WuwaVersionNotice.lines(html));
    }

    /** "… (UTC+8) 시작" 또는 "… (UTC+8)에 점검"이라고 적힌 첫 시각 */
    private static Instant start(List<String> lines) {
        for (String line : lines) {
            if (line.length() > MAX_LINE || !STARTS.matcher(line).find()) {
                continue;
            }
            Matcher time = TIME.matcher(line);
            if (time.find()) {
                try {
                    return LocalDateTime.of(Integer.parseInt(time.group(1)), Integer.parseInt(time.group(2)), Integer.parseInt(time.group(3)),
                            Integer.parseInt(time.group(4)), Integer.parseInt(time.group(5))).toInstant(ZoneOffset.ofHours(8));
                } catch (DateTimeException e) {
                    return null;
                }
            }
        }
        return null;
    }
}
