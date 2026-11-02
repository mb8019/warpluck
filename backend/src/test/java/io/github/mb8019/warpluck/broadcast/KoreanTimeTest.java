package io.github.mb8019.warpluck.broadcast;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

class KoreanTimeTest {

    private static final Instant OCT_21 = Instant.parse("2026-10-21T04:00:04Z");

    private static Instant first(String text, Instant postedAt) {
        KoreanTime.Found found = KoreanTime.first(text, postedAt);
        return found == null ? null : found.at();
    }

    @Test
    void readsTheFormatsEachGameUses() {
        // 원신, 스타레일, 젠레스(연도 없음), 블루 아카이브
        assertThat(first("특별 방송이 2026년 10월 23일 21:00(한국 시간)에 공식 YouTube 채널에서", OCT_21)).isEqualTo("2026-10-23T12:00:00Z");
        assertThat(first("🕙 2026/10/30 20:30 (한국 시간) 〈붕괴: 스타레일〉", OCT_21)).isEqualTo("2026-10-30T11:30:00Z");
        assertThat(first("특별 방송이 10월 9일 20:30(KST)에 시작됩니다!", Instant.parse("2026-10-05T04:00:03Z"))).isEqualTo("2026-10-09T11:30:00Z");
        assertThat(first("11월 7일(토) 낮 12시", OCT_21)).isEqualTo("2026-11-07T03:00:00Z");
        assertThat(first("11월 8일 (일) 오후 7시 30분", OCT_21)).isEqualTo("2026-11-08T10:30:00Z");
        assertThat(first("11월 8일 일요일 저녁 8시 반", OCT_21)).isEqualTo("2026-11-08T11:30:00Z");
        assertThat(first("11월 8일\n낮 1시", OCT_21)).isEqualTo("2026-11-08T04:00:00Z");
        assertThat(first("11월 8일 오전 12시", OCT_21)).isEqualTo("2026-11-07T15:00:00Z");
        assertThat(first("11월 8일 밤 12시", OCT_21)).isEqualTo("2026-11-08T15:00:00Z");
        assertThat(first("2026.11.08 19:00", OCT_21)).isEqualTo("2026-11-08T10:00:00Z");
    }

    @Test
    void needsATimeRightAfterTheDate() {
        // 날짜만 있는 행사 기간, 버전 번호는 방송 시각이 아니다
        assertThat(first("행사 기간: 11월 7일(토) ~ 11월 8일(일)", OCT_21)).isNull();
        assertThat(first("4.7 버전 「지금, 뭇별을 웃음으로」 프리뷰", OCT_21)).isNull();
        assertThat(first("11월 7일에 공개될 신규 학생 3명", OCT_21)).isNull();
        assertThat(first("", OCT_21)).isNull();
        assertThat(first(null, OCT_21)).isNull();
        // 있을 수 없는 날짜·시각
        assertThat(first("2월 30일 20:00", OCT_21)).isNull();
        assertThat(first("11월 8일 25:00", OCT_21)).isNull();
        assertThat(first("11월 8일 오후 13시", OCT_21)).isNull();
    }

    @Test
    void movesADateWithoutAYearToNextYearWhenItIsLongPast() {
        // 12월 공지의 1월 방송
        assertThat(first("1월 5일 20:00", Instant.parse("2026-12-28T04:00:00Z"))).isEqualTo("2027-01-05T11:00:00Z");
        // 공지 며칠 전 날짜는 그해 그대로 (지난 방송을 다시 말하는 경우)
        assertThat(first("10월 15일 20:00", OCT_21)).isEqualTo("2026-10-15T11:00:00Z");
    }

    @Test
    void findsEveryTimeInOrder() {
        List<KoreanTime.Found> all = KoreanTime.all("11월 7일(토) 낮 12시 [토요일]\n11월 8일(일) 낮 12시 [일요일]", OCT_21, 5);
        assertThat(all).extracting(KoreanTime.Found::at).containsExactly(Instant.parse("2026-11-07T03:00:00Z"), Instant.parse("2026-11-08T03:00:00Z"));
        assertThat(KoreanTime.all("11월 7일 12:00, 11월 8일 12:00, 11월 9일 12:00", OCT_21, 2)).hasSize(2);
    }
}
