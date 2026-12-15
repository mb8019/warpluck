package io.github.mb8019.warpluck.income;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class WuwaVersionNoticeTest {

    static JsonNode article(int id) {
        try (InputStream in = WuwaVersionNoticeTest.class.getClassLoader().getResourceAsStream("income/wuwa-article-" + id + ".json")) {
            return JsonMapper.shared().readTree(in.readAllBytes());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static GameVersion read(int id) {
        JsonNode article = article(id);
        return WuwaVersionNotice.read(article.path("articleTitle").asString(""), article.path("articleContent").asString(""));
    }

    @Test
    void readsTheVersionThatSaysWhatEndsWithIt() {
        GameVersion version = read(5784);

        assertThat(version.number()).isEqualTo(308);
        assertThat(version.label()).isEqualTo("3.8");
        assertThat(version.name()).isEqualTo("아득한 꿈속, 잔잔히 스러진 백합");
        // 점검 시간: 2026년 11월 12일 05:00 (한국 시간)
        assertThat(version.startsAt()).isEqualTo(Instant.parse("2026-11-11T20:00:00Z"));
        // "3.8 버전 종료 시 함께 종료"되는 종말 매트릭스가 12월 22일 04:59에 끝난다
        assertThat(version.endsAt()).isEqualTo(Instant.parse("2026-12-21T20:00:00Z"));
        assertThat(version.estimatedEnd()).isFalse();
        assertThat(version.rewards()).containsExactly(new GameVersion.Reward("점검 보상", 300), new GameVersion.Reward("문제 수정 보상", 300));
    }

    @Test
    void estimatesTheEndFromTheSevenDayAttendanceEvent() {
        GameVersion version = read(5572);

        assertThat(version.label()).isEqualTo("3.7");
        assertThat(version.name()).isEqualTo("거울에 잠긴 허상, 마음이 비추는 인간 세상");
        assertThat(version.startsAt()).isEqualTo(Instant.parse("2026-09-29T20:00:00Z"));
        // [조월의 선물] 7일 출석 이벤트가 11월 11일 04:59에 끝난다: 다음 날 05:00 (실제 3.8 점검 시작과 같다)
        assertThat(version.endsAt()).isEqualTo(Instant.parse("2026-11-11T20:00:00Z"));
        assertThat(version.estimatedEnd()).isTrue();
        assertThat(version.rewards()).extracting(GameVersion.Reward::amount).containsExactly(300, 300);
    }

    @Test
    void readsAnOlderNoticeToo() {
        GameVersion version = read(5358);

        assertThat(version.label()).isEqualTo("3.6");
        assertThat(version.startsAt()).isEqualTo(Instant.parse("2026-08-19T20:00:00Z"));
        // 9월 29일 04:59 다음 날 05:00 = 3.7 점검 시작
        assertThat(version.endsAt()).isEqualTo(Instant.parse("2026-09-29T20:00:00Z"));
        assertThat(version.rewards()).hasSize(2);
    }

    @Test
    void tellsVersionNoticesFromOtherNotices() {
        assertThat(WuwaVersionNotice.version("「선택하지 않은 꿈」 3.4 버전 내용 안내")).isEqualTo(304);
        assertThat(WuwaVersionNotice.version("「아득한 꿈속, 잔잔히 스러진 백합」 3.8 버전 업데이트 내용 안내")).isEqualTo(308);
        assertThat(WuwaVersionNotice.version("「새 이름」 4.0 버전 업데이트 내용 안내")).isEqualTo(400);
        assertThat(WuwaVersionNotice.version("[노을에 깃든 이슬] 무기 이벤트 튜닝")).isEqualTo(-1);
        assertThat(WuwaVersionNotice.version("3.8 버전 업데이트 점검 사전 안내")).isEqualTo(-1);
        assertThat(WuwaVersionNotice.version(null)).isEqualTo(-1);
    }

    @Test
    void refusesWhatItCannotRead() {
        String title = "「이름」 3.9 버전 업데이트 내용 안내";
        assertThat(WuwaVersionNotice.read(title, "<p>점검 시간은 나중에 알려 드려요</p>")).isNull();
        assertThat(WuwaVersionNotice.read(title, null)).isNull();
        assertThat(WuwaVersionNotice.read("다른 공지", "<p>✦점검 시간: 2026년 11월 12일 05:00 ~ 2026년 11월 12일 12:00</p>")).isNull();
        // 달력에 없는 날, 터무니없는 보상, 너무 가깝거나 먼 끝은 읽지 않는다
        GameVersion odd = WuwaVersionNotice.read(title, "<p>✦점검 시간: 2026년 11월 12일 05:00 ~ 2026년 11월 12일 12:00</p>"
                + "<p>✦점검 보상: 별의 소리*999999</p><p>✦문제 수정 보상: 별의 소리*0</p>"
                + "<p>[선물] 7일 출석 이벤트</p><p>✦이벤트 기간: 3.9 버전 업데이트 후 ~ 2026년 13월 45일 04:59</p>"
                + "<p>현재 이벤트는 3.9 버전 종료 시 함께 종료될 예정</p><p>✦[무언가] 종료 시간: 2026년 11월 13일 04:59</p>");
        assertThat(odd.startsAt()).isEqualTo(Instant.parse("2026-11-11T20:00:00Z"));
        assertThat(odd.endsAt()).isNull();
        assertThat(odd.rewards()).isEmpty();
    }

    @Test
    void readsRewardsOnOneLineAndCountsARepeatOnce() {
        String title = "「이름」 3.9 버전 업데이트 내용 안내";
        GameVersion version = WuwaVersionNotice.read(title, "<p>✦점검 시간: 2026년 11월 12일 05:00 ~ 2026년 11월 12일 12:00</p>"
                + "<p>✦점검 보상: 별의 소리*300, 결정 용제*2 ✦문제 수정 보상: 별의 소리*300</p>"
                + "<p>[보상 안내]</p><p>✦점검 보상: 별의 소리*300</p>");
        assertThat(version.rewards()).containsExactly(new GameVersion.Reward("점검 보상", 300), new GameVersion.Reward("문제 수정 보상", 300));
    }

    @Test
    void onlyTakesAnEndTimeCloseUnderTheEndsWithTheVersionLine() {
        String title = "「이름」 3.9 버전 업데이트 내용 안내";
        StringBuilder far = new StringBuilder("<p>✦점검 시간: 2026년 11월 12일 05:00 ~ 2026년 11월 12일 12:00</p><p>이벤트는 3.9 버전 종료 시 함께 종료될 예정</p>");
        for (int i = 0; i < 20; i++) {
            far.append("<p>다른 이야기</p>");
        }
        far.append("<p>✦종료 시간: 2026년 12월 22일 04:59</p>");
        assertThat(WuwaVersionNotice.read(title, far.toString()).endsAt()).isNull();
        // 다른 대괄호 제목이 끼면 그 아래의 종료 시간도 버전의 끝이 아니다
        String other = "<p>✦점검 시간: 2026년 11월 12일 05:00 ~ 2026년 11월 12일 12:00</p><p>이벤트는 3.9 버전 종료 시 함께 종료될 예정</p>"
                + "<p>[다른 이벤트]</p><p>✦종료 시간: 2026년 12월 22일 04:59</p>";
        assertThat(WuwaVersionNotice.read(title, other).endsAt()).isNull();
        // 아주 큰 글은 읽지 않는다
        assertThat(WuwaVersionNotice.read(title, "<p>✦점검 시간: 2026년 11월 12일 05:00</p>" + "가".repeat(2_000_001))).isNull();
    }
}
