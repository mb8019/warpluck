package io.github.mb8019.warpluck.limbus;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;

import io.github.mb8019.warpluck.notify.YoutubeFeed;

class VideoScheduleTest {

    private static YoutubeFeed.Video video(String title, String description) {
        return new YoutubeFeed.Video("jWYcZpYtdls", title, Instant.parse("2026-10-23T09:00:25Z"), false, description);
    }

    @Test
    void readsANewIdentityVideo() {
        VideoSchedule.Entry entry = VideoSchedule.parse(video("LimbusCompany [000] 오트쿠튀르::르루주 바느질의 왕 히스클리프", """
                2026.10.29 (KST) 신규 인격 특정 추출
                [000] 오트쿠튀르::르루주 바느질의 왕 히스클리프
                [000] 오트쿠튀르::르누아르 3F 방송실 홍루

                ※ 오트쿠튀르::르루주 바느질의 왕 히스클리프, 오트쿠튀르::르누아르 3F 방송실 홍루는 시즌 8 인격에 해당합니다.""")).orElseThrow();

        assertThat(entry.date()).isEqualTo(LocalDate.of(2026, 10, 29));
        assertThat(entry.kind()).isEqualTo("identity");
        assertThat(entry.title()).isEqualTo("신규 인격 특정 추출");
        assertThat(entry.names()).containsExactly("[000] 오트쿠튀르::르루주 바느질의 왕 히스클리프", "[000] 오트쿠튀르::르누아르 3F 방송실 홍루");
        assertThat(entry.until()).isNull();
        assertThat(entry.url()).isEqualTo("https://www.youtube.com/watch?v=jWYcZpYtdls");
        assertThat(entry.walpurgis()).isFalse();
    }

    @Test
    void readsAnEgoVideoWithItsEndAndIgnoresTheListBelow() {
        VideoSchedule.Entry entry = VideoSchedule.parse(video("LimbusCompany [TETH] 입주 신고 그레고르", """
                2026.09.03 (KST) 신규 E.G.O 특정 추출
                [TETH] 입주 신고 그레고르

                ※ 입주 신고 그레고르는 시즌 7 E.G.O에 해당합니다.
                ※ 신규 E.G.O 특정 추출 - 입주 신고 그레고르는 9월 17일(목) 06시(KST)까지 진행하는 점 참고 부탁드립니다.

                E.G.O 5단계 환상 해석 개방 - [ZAYIN] 소다 료슈
                [TETH] 9장 2절 파우스트""")).orElseThrow();

        assertThat(entry.kind()).isEqualTo("ego");
        assertThat(entry.names()).containsExactly("[TETH] 입주 신고 그레고르");
        // 한국 시간 9월 17일 06시
        assertThat(entry.until()).isEqualTo(Instant.parse("2026-09-16T21:00:00Z"));
    }

    @Test
    void guessesTheKindFromGradesAndReadsSeasonVideos() {
        assertThat(VideoSchedule.parse(video("LimbusCompany [000] 동부 섕크 협회 3과 홍루", """
                2026.08.20 (KST) 신규 특정 추출
                [000] 동부 섕크 협회 3과 홍루""")).orElseThrow().kind()).isEqualTo("identity");
        assertThat(VideoSchedule.parse(video("x", """
                2026.08.20 (KST) 신규 특정 추출
                [WAW] 무언가""")).orElseThrow().kind()).isEqualTo("ego");
        assertThat(VideoSchedule.parse(video("x", "2026.08.20 (KST) 신규 특정 추출")).orElseThrow().kind()).isEqualTo("extraction");

        VideoSchedule.Entry pv = VideoSchedule.parse(video("[Limbus Company - PV] Chapter.10 - PUNCTUM", """
                Limbus Company

                Season8 - PUNCTUM
                2026.09.17 (KST)

                본 영상은 개발 중인 영상으로, 실제 플레이와 다를 수 있습니다.""")).orElseThrow();
        assertThat(pv.kind()).isEqualTo("season");
        assertThat(pv.title()).isEqualTo("Season8 - PUNCTUM");
        assertThat(pv.date()).isEqualTo(LocalDate.of(2026, 9, 17));
        assertThat(pv.names()).isEmpty();
    }

    @Test
    void marksWalpurgisVideosAndSkipsOnesWithoutADate() {
        VideoSchedule.Entry pv = VideoSchedule.parse(video("[Limbus Company - PV] The 10th Walpurgis Night", """
                Limbus Company

                The 10th Walpurgis Night
                2027.01.08 (KST)""")).orElseThrow();
        assertThat(pv.kind()).isEqualTo("walpurgis");
        assertThat(pv.walpurgis()).isTrue();
        assertThat(pv.date()).isEqualTo(LocalDate.of(2027, 1, 8));

        VideoSchedule.Entry identity = VideoSchedule.parse(video("LimbusCompany [000] 발푸 인격", """
                2027.01.08 (KST) 발푸르기스의 밤 신규 인격 특정 추출
                [000] 새벽 사무소 해결사 무언가""")).orElseThrow();
        assertThat(identity.kind()).isEqualTo("walpurgis");
        assertThat(identity.names()).containsExactly("[000] 새벽 사무소 해결사 무언가");

        assertThat(VideoSchedule.parse(video("[ Limbus Company - OST ] Chapter 10", "Limbus Company Original Soundtrack\n00:00 Punctum"))).isEmpty();
        assertThat(VideoSchedule.parse(video("x", "2026.13.40 (KST) 신규 인격 특정 추출"))).isEmpty();
        assertThat(VideoSchedule.parse(video("x", null))).isEmpty();
    }

    @Test
    void readsEndTimesAcrossTheYearAndCapsLongText() {
        assertThat(VideoSchedule.until("1월 7일(목) 06시(KST)까지", LocalDate.of(2026, 12, 24)))
                .isEqualTo(Instant.parse("2027-01-06T21:00:00Z"));
        assertThat(VideoSchedule.until("9월 17일 24시까지", LocalDate.of(2026, 9, 3))).isEqualTo(Instant.parse("2026-09-17T15:00:00Z"));
        assertThat(VideoSchedule.until("2월 30일(월) 06시(KST)까지", LocalDate.of(2026, 2, 1))).isNull();
        assertThat(VideoSchedule.until("상시", LocalDate.of(2026, 2, 1))).isNull();

        StringBuilder many = new StringBuilder("2026.10.29 (KST) 신규 인격 특정 추출\n");
        for (int i = 0; i < 30; i++) {
            many.append("[000] ").append("이름".repeat(100)).append(i).append('\n');
        }
        VideoSchedule.Entry entry = VideoSchedule.parse(video("x", many.toString())).orElseThrow();
        assertThat(entry.names()).hasSize(VideoSchedule.MAX_NAMES);
        assertThat(entry.names().getFirst()).hasSize(VideoSchedule.MAX_TEXT + 1).endsWith("…");
    }
}
