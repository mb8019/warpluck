package io.github.mb8019.warpluck.broadcast;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.time.Instant;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

class NexonBroadcastsTest {

    private static final String NOTICE = "https://forum.nexon.com/bluearchive/board_view?board=1039&thread=3568646";

    @Test
    void readsBothDaysOfTheFifthAnniversaryBroadcast() {
        JsonNode thread = Fixtures.json("nexon-thread-3568646.json");
        assertThat(NexonBroadcasts.isBroadcast(thread.path("title").asString())).isTrue();
        assertThat(NexonBroadcasts.parse("3568646", thread.path("title").asString(), thread.path("content").asString(),
                Instant.ofEpochSecond(thread.path("createDate").asLong()), NOTICE))
                .extracting(Broadcast::id, Broadcast::region, Broadcast::title, Broadcast::startsAt, Broadcast::watchUrl, Broadcast::noticeUrl)
                .containsExactly(
                        tuple("bluearchive-kr-3568646-1", "kr", "5주년 특별 생방송 (1일차)", Instant.parse("2026-11-07T03:00:00Z"),
                                "https://www.youtube.com/live/LHjOwvjrrVE", NOTICE),
                        tuple("bluearchive-kr-3568646-2", "kr", "5주년 특별 생방송 (2일차)", Instant.parse("2026-11-08T03:00:00Z"),
                                "https://www.youtube.com/live/Xitk8QV_n_g", NOTICE));
    }

    @Test
    void picksBroadcastNoticesByTitle() {
        assertThat(NexonBroadcasts.isBroadcast("[특별 생방송] ‘5주년 특별 생방송’ 사전 안내")).isTrue();
        assertThat(NexonBroadcasts.isBroadcast("[공지] 4.5주년 특별 방송 안내")).isTrue();
        assertThat(NexonBroadcasts.isBroadcast("(추가 안내) [당첨 안내] 디지털 라이브 포토카드 퀴즈 이벤트 당첨자 안내")).isFalse();
        assertThat(NexonBroadcasts.isBroadcast("[이벤트] 특별 생방송 기대평 이벤트 안내")).isFalse();
        assertThat(NexonBroadcasts.isBroadcast("[점검] 11/10(화) 정기 점검 안내")).isFalse();
        assertThat(NexonBroadcasts.isBroadcast(null)).isFalse();
        assertThat(NexonBroadcasts.cleanTitle("[특별 생방송] ‘5주년 특별 생방송’ 사전 안내")).isEqualTo("5주년 특별 생방송");
        assertThat(NexonBroadcasts.cleanTitle("[공지] 블루 아카이브 특별 방송 예고")).isEqualTo("블루 아카이브 특별 방송");
    }

    @Test
    void usesTheScheduleSectionAndTheChannelWhenStreamsDoNotMatch() {
        String html = "<p>행사 운영 시간 11월 7일(토) 오전 10시 ~ 오후 6시</p><p>방송 일시</p><table><tr><td>11월 7일(토) 오후 2시</td></tr>"
                + "<tr><td>11월 7일(토) 오후 5시 30분</td></tr></table><p><a href=\"https://www.youtube.com/@bluearchive_kr\">공식 채널</a></p>";
        assertThat(NexonBroadcasts.parse("9", "[생방송] 무대 생방송 안내", html, Instant.parse("2026-11-01T00:00:00Z"), NOTICE))
                .extracting(Broadcast::title, Broadcast::startsAt, Broadcast::watchUrl)
                .containsExactly(
                        tuple("무대 생방송 (1부)", Instant.parse("2026-11-07T05:00:00Z"), "https://www.youtube.com/@bluearchive_kr"),
                        tuple("무대 생방송 (2부)", Instant.parse("2026-11-07T08:30:00Z"), "https://www.youtube.com/@bluearchive_kr"));
    }

    @Test
    void returnsNothingWithoutATime() {
        assertThat(NexonBroadcasts.parse("9", "[특별 생방송] 사전 안내", "<p>방송 일정은 추후 공개됩니다.</p>", Instant.parse("2026-11-01T00:00:00Z"),
                NOTICE)).isEmpty();
        assertThat(NexonBroadcasts.parse("9", "[특별 생방송] 사전 안내", null, Instant.parse("2026-11-01T00:00:00Z"), NOTICE)).isEmpty();
        // 공지보다 한참 전 시각은 고르지 않는다
        assertThat(NexonBroadcasts.parse("9", "[특별 생방송] 다시 보기", "<p>방송 일시: 2025년 2월 1일 오후 7시</p>", Instant.parse("2026-11-01T00:00:00Z"),
                NOTICE)).isEmpty();
    }

    @Test
    void flattensTablesAndEntities() {
        assertThat(NexonBroadcasts.flatten("<td><span>11월 </span><span>7일(토)</span></td><td>낮&nbsp;12시</td><p>A &amp; B</p>"))
                .isEqualTo("11월 7일(토)\n낮 12시\nA & B");
    }
}
