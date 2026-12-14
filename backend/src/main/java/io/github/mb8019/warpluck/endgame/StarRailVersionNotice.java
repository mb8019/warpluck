package io.github.mb8019.warpluck.endgame;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 스타레일 버전 업데이트 안내에서 버전 기간과 글로 적힌 보상을 읽는다. 공지에는 이렇게 적혀 있다:
 * <pre>
 * 4.7 버전 기간은 4.7 버전 업데이트 후 ~ 2026/12/23 07:00 (한국 시간)입니다.
 * ■ 업데이트 시간
 * 2026/11/11 07:00 (한국 시간)에 시작되며 예상 소요 시간은 5시간입니다.
 * ● 서버 점검 보상
 * 보상 내용: 성옥*300
 * 문제수정 보상
 * 보상 내용: 성옥*300
 * …
 * 「아하의 은총」: … 누적 출석체크 시 「별의 궤도 전용티켓」*20을 획득할 수 있습니다!
 * </pre>
 * 이벤트마다의 성옥은 그림으로만 실려서 여기서는 읽지 못한다.
 */
final class StarRailVersionNotice {

    /** "4.7 버전 「지금, 뭇별을 웃음으로」 버전 업데이트 안내" */
    private static final Pattern SUBJECT = Pattern.compile("^\\s*(\\d{1,2})\\.(\\d{1,2})\\s*버전\\s*「([^」]{1,40})」");
    private static final Pattern PERIOD = Pattern.compile("버전\\s*기간은");
    private static final Pattern REWARD_TITLE = Pattern.compile("^[●■▌\\s]*(서버\\s*점검\\s*보상|문제\\s*수정\\s*보상)\\s*$");
    private static final Pattern REWARD_JADE = Pattern.compile("보상\\s*내용\\s*[:：]\\s*성옥\\s*[*×xX]\\s*(\\d{1,6})");
    private static final Pattern LOGIN_TICKETS = Pattern.compile("별의\\s*궤도\\s*전용티켓」?\\s*[*×xX]\\s*(\\d{1,3})");
    /** 보상 제목 아래 이 줄 안에 "보상 내용"이 있어야 그 보상으로 본다 */
    private static final int REWARD_LOOKAHEAD = 2;
    /** 터무니없는 값은 읽지 않는다 */
    private static final int MAX_JADE = 5_000;
    private static final int MAX_TICKETS = 50;

    private StarRailVersionNotice() {
    }

    /** 제목과 본문(HTML)에서 읽는다. 제목이 버전 업데이트 안내가 아니면 null */
    static StarRailVersion read(String subject, String html, Instant postedAt) {
        Matcher title = subject == null ? null : SUBJECT.matcher(subject);
        if (title == null || !title.find() || postedAt == null) {
            return null;
        }
        int number = Integer.parseInt(title.group(1)) * 100 + Integer.parseInt(title.group(2));
        String label = Integer.parseInt(title.group(1)) + "." + Integer.parseInt(title.group(2));
        List<String> lines = StarRailEndgame.lines(html);
        Instant start = StarRailEndgame.maintenanceStart(String.join("\n", lines));
        if (start == null || start.isAfter(postedAt)) {
            // 공지는 점검이 시작한 뒤에 올라온다: 그보다 늦은 시각이 읽혔으면 믿지 않는다
            start = postedAt;
        }
        Instant end = null;
        List<StarRailVersion.Reward> rewards = new ArrayList<>();
        int tickets = 0;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (end == null && PERIOD.matcher(line).find()) {
                Instant[] period = StarRailEndgame.period(line, postedAt);
                if (period != null && period[1].isAfter(start)) {
                    end = period[1];
                }
            }
            Matcher reward = REWARD_TITLE.matcher(line);
            if (reward.matches()) {
                for (int next = i + 1; next <= i + REWARD_LOOKAHEAD && next < lines.size(); next++) {
                    Matcher jade = REWARD_JADE.matcher(lines.get(next));
                    if (jade.find()) {
                        int amount = Integer.parseInt(jade.group(1));
                        if (amount > 0 && amount <= MAX_JADE) {
                            rewards.add(new StarRailVersion.Reward(reward.group(1).replaceAll("\\s+", " "), amount));
                        }
                        break;
                    }
                }
            }
            if (line.contains("출석체크")) {
                Matcher ticket = LOGIN_TICKETS.matcher(line);
                while (ticket.find()) {
                    int amount = Integer.parseInt(ticket.group(1));
                    if (amount <= MAX_TICKETS) {
                        tickets = Math.max(tickets, amount);
                    }
                }
            }
        }
        return new StarRailVersion(number, label, title.group(3).strip(), start, end, List.copyOf(rewards), tickets);
    }
}
