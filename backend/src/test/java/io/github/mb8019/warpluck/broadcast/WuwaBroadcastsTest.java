package io.github.mb8019.warpluck.broadcast;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

import io.github.mb8019.warpluck.notify.YoutubeFeed;

class WuwaBroadcastsTest {

    private static YoutubeFeed.Video video(String id, String title, String published) {
        return new YoutubeFeed.Video(id, title, Instant.parse(published), false, null);
    }

    @Test
    void picksVersionBroadcastsFromChannelTitles() {
        // 공식 채널 라이브 목록의 실제 제목 (2026-11-05)
        List<YoutubeFeed.Video> videos = List.of(
                video("Ic8dDOPKdlE", "Wuthering Waves Version 3.8 Preview Special Broadcast", "2026-10-29T02:25:00Z"),
                video("aaaaaaaaaaa", "Character Showcase | Lynae \"Spectrum Unleashed\"", "2026-10-28T10:00:00Z"),
                video("nMa_e5ChL6w", "Wuthering Waves Version 3.7 Preview Special Broadcast", "2026-09-17T02:00:00Z"),
                video("bbbbbbbbbbb", "Wuthering Waves Version 3.0 Countdown Livestream", "2026-03-01T02:00:00Z"),
                video("ccccccccccc", "Wuthering Waves Version 2.6 Coming Soon!", "2025-08-01T02:00:00Z"),
                video("ddddddddddd", "Wuthering Waves Version 1.3 Black Shores Broadcast", "2024-09-01T02:00:00Z"),
                video("eeeeeeeeeee", "Wuthering Waves Version 3.6 Special Broadcast Highlights", "2026-08-10T02:00:00Z"),
                video("fffffffffff", "Wuthering Waves Version 2.0 Special Program", "2025-01-01T02:00:00Z"),
                // 같은 버전이 또 오면 먼저(최신) 것만
                video("ggggggggggg", "Wuthering Waves Version 3.7 Preview Special Broadcast", "2026-09-10T02:00:00Z"));
        assertThat(WuwaBroadcasts.candidates(videos)).extracting(WuwaBroadcasts.Candidate::videoId, WuwaBroadcasts.Candidate::version)
                .containsExactly(tuple("Ic8dDOPKdlE", "3.8"), tuple("nMa_e5ChL6w", "3.7"), tuple("fffffffffff", "2.0"));
    }

    @Test
    void skipsShortsAndOddIds() {
        List<YoutubeFeed.Video> videos = List.of(
                new YoutubeFeed.Video("Ic8dDOPKdlE", "Wuthering Waves Version 3.8 Preview Special Broadcast", Instant.EPOCH, true, null),
                new YoutubeFeed.Video("../watch", "Wuthering Waves Version 3.8 Preview Special Broadcast", Instant.EPOCH, false, null),
                new YoutubeFeed.Video("hhhhhhhhhhh", null, Instant.EPOCH, false, null));
        assertThat(WuwaBroadcasts.candidates(videos)).isEmpty();
    }

    @Test
    void readsStartFromWatchPage() {
        assertThat(WuwaBroadcasts.startOf(Fixtures.text("youtube-watch-Ic8dDOPKdlE.html"))).isEqualTo(Instant.parse("2026-11-06T11:00:00Z"));
        // 끝난 방송은 실제 시작 시각이 남는다
        assertThat(WuwaBroadcasts.startOf("{\"liveBroadcastDetails\":{\"isLiveNow\":false,\"startTimestamp\":\"2026-09-19T11:00:12+00:00\","
                + "\"endTimestamp\":\"2026-09-19T12:13:40+00:00\"}}")).isEqualTo(Instant.parse("2026-09-19T11:00:12Z"));
        // liveBroadcastDetails가 없으면 예약 화면의 시각
        assertThat(WuwaBroadcasts.startOf("{\"scheduledStartTime\":\"1793962800\"}")).isEqualTo(Instant.parse("2026-11-06T11:00:00Z"));
    }

    @Test
    void unknownWithoutStart() {
        assertThat(WuwaBroadcasts.startOf(null)).isNull();
        assertThat(WuwaBroadcasts.startOf("<HTML><TITLE>302 Moved</TITLE></HTML>")).isNull();
        assertThat(WuwaBroadcasts.startOf("{\"liveBroadcastDetails\":{\"isLiveNow\":false,\"startTimestamp\":\"2026-13-45T99:00:00+00:00\"}}")).isNull();
        // 일반 영상
        assertThat(WuwaBroadcasts.startOf("{\"publishDate\":\"2026-10-28T19:25:00-07:00\"}")).isNull();
    }

    @Test
    void koreanTitle() {
        assertThat(WuwaBroadcasts.title("3.8")).isEqualTo("3.8 버전 프리뷰 특별 방송");
        assertThat(WuwaBroadcasts.watchUrl("Ic8dDOPKdlE")).isEqualTo("https://www.youtube.com/watch?v=Ic8dDOPKdlE");
    }
}
