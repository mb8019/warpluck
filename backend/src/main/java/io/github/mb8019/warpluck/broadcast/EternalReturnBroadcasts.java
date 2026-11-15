package io.github.mb8019.warpluck.broadcast;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.mb8019.warpluck.eternalreturn.EternalReturnNotices;

/**
 * 이터널 리턴 특별방송: 님블뉴런 스팀 공지(한국어판)의 "개발팀과의 만남 for Season 13 방송 안내" 같은 방송 안내.
 * <pre>
 * [개발팀과의 만남 for Season 13 방송 안내]
 * 1. 생방송 일정
 * - 2026년 11월 3일 (화) 20:00 (KST)
 * 2. 생방송 채널
 * </pre>
 * 쿠폰·설문조사·당첨자 안내와 스트리머 방송은 빼고, 제목이 "방송 안내"인 공지만 고른다. 보러 가는 곳은 본문의 공식 유튜브 링크.
 */
final class EternalReturnBroadcasts {

    static final String GAME = "eternalreturn";
    private static final Pattern TITLE = Pattern.compile("방송\\s*안내\\s*$");
    private static final Pattern EXCLUDE = Pattern.compile("쿠폰|설문|당첨|스트리머|드롭스");
    private static final Pattern HEADING = Pattern.compile("^\\[(.{2,60}?)\\s*방송\\s*안내]$");
    private static final Pattern SCHEDULE = Pattern.compile("(?:생)?방송\\s*일정");

    private EternalReturnBroadcasts() {
    }

    static List<Broadcast> parse(List<EternalReturnNotices.Notice> notices) {
        List<Broadcast> out = new ArrayList<>();
        if (notices == null) {
            return out;
        }
        for (EternalReturnNotices.Notice notice : notices) {
            String title = notice.title() == null ? "" : notice.title().strip();
            if (notice.postedAt() == null || !TITLE.matcher(title).find() || EXCLUDE.matcher(title).find()) {
                continue;
            }
            List<String> lines = notice.lines();
            String name = title.replaceFirst("\\s*방송\\s*안내\\s*$", "");
            for (String line : lines) {
                Matcher heading = HEADING.matcher(line);
                if (heading.matches()) {
                    name = heading.group(1).strip();
                    break;
                }
            }
            KoreanTime.Found when = null;
            for (int i = 0; i < lines.size() && when == null; i++) {
                if (SCHEDULE.matcher(lines.get(i)).find()) {
                    String near = String.join(" ", lines.subList(i, Math.min(lines.size(), i + 3)));
                    when = KoreanTime.first(near, notice.postedAt());
                }
            }
            if (when == null) {
                when = KoreanTime.first(String.join(" ", lines.subList(0, Math.min(lines.size(), 6))), notice.postedAt());
            }
            String watch = Links.best(String.join(" ", notice.links()));
            out.add(new Broadcast(GAME + "-" + notice.gid(), GAME, null, name.isBlank() ? "특별방송" : name, when == null ? null : when.at(),
                    watch != null ? watch : Links.CHANNELS.get(GAME), notice.url(), notice.postedAt()));
        }
        return out;
    }
}
