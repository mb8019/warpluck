package io.github.mb8019.warpluck.broadcast;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.mb8019.warpluck.notify.YoutubeFeed;

/**
 * 명조 버전 특별방송. 쿠로 게임즈는 공식 공지에 방송 일정을 따로 올리지 않고, 공식 유튜브(@WutheringWaves)에
 * "Wuthering Waves Version 3.8 Preview Special Broadcast" 라이브를 며칠 전에 예약해 둔다.
 * 채널 RSS에서 그 영상을 고르고, 시작 시각은 영상 페이지의 liveBroadcastDetails.startTimestamp에서 읽는다
 * (RSS에는 예약한 때만 있고 방송 시각은 없다).
 */
final class WuwaBroadcasts {

    /** "Version 3.8 Preview Special Broadcast", "Version 2.0 Special Program" (카운트다운·예고 영상은 빠진다) */
    private static final Pattern TITLE = Pattern.compile("\\bversion\\s+(\\d{1,2}\\.\\d{1,2})\\s+(?:preview\\s+)?special\\s+(?:broadcast|program)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern NOT_MAIN = Pattern.compile("countdown|coming soon|pre-live|replay|highlight", Pattern.CASE_INSENSITIVE);
    /** 영상 페이지의 "liveBroadcastDetails":{"isLiveNow":false,"startTimestamp":"2026-11-06T11:00:00+00:00"} */
    private static final Pattern START = Pattern.compile("\"liveBroadcastDetails\":\\{[^}]{0,300}?\"startTimestamp\":\"([0-9T:+\\-.Z]{20,32})\"");
    /** 예약 화면의 "scheduledStartTime":"1793962800" (초). liveBroadcastDetails가 없을 때 */
    private static final Pattern SCHEDULED = Pattern.compile("\"scheduledStartTime\":\"(\\d{9,11})\"");
    private static final Pattern VIDEO_ID = Pattern.compile("[A-Za-z0-9_-]{11}");

    private WuwaBroadcasts() {
    }

    /** 버전 특별방송 영상 하나 */
    record Candidate(String videoId, String version, Instant published) {
    }

    /** RSS 영상 중 버전 특별방송 (최신 먼저, 같은 버전은 나중 영상) */
    static List<Candidate> candidates(List<YoutubeFeed.Video> videos) {
        List<Candidate> out = new ArrayList<>();
        for (YoutubeFeed.Video video : videos) {
            if (video.id() == null || !VIDEO_ID.matcher(video.id()).matches() || video.title() == null || video.shorts()) {
                continue;
            }
            Matcher title = TITLE.matcher(video.title());
            if (!title.find() || NOT_MAIN.matcher(video.title()).find()) {
                continue;
            }
            if (out.stream().noneMatch(c -> c.version().equals(title.group(1)))) {
                out.add(new Candidate(video.id(), title.group(1), video.published()));
            }
        }
        return out;
    }

    /** 영상 페이지에서 방송 시작 시각 (예약 시각, 방송 중·끝난 뒤에는 실제 시작 시각). 없으면 null */
    static Instant startOf(String html) {
        if (html == null) {
            return null;
        }
        Matcher start = START.matcher(html);
        if (start.find()) {
            try {
                return OffsetDateTime.parse(start.group(1)).toInstant();
            } catch (DateTimeException e) {
                // 아래 예약 시각으로
            }
        }
        Matcher scheduled = SCHEDULED.matcher(html);
        return scheduled.find() ? Instant.ofEpochSecond(Long.parseLong(scheduled.group(1))) : null;
    }

    /** "3.8 버전 프리뷰 특별 방송" */
    static String title(String version) {
        return version + " 버전 프리뷰 특별 방송";
    }

    static String watchUrl(String videoId) {
        return "https://www.youtube.com/watch?v=" + videoId;
    }
}
