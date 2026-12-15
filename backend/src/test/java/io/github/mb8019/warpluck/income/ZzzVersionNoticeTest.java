package io.github.mb8019.warpluck.income;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import org.junit.jupiter.api.Test;

class ZzzVersionNoticeTest {

    private static final ZzzVersionNotice READER = new ZzzVersionNotice();
    private static final Instant POSTED = Instant.parse("2026-12-01T23:00:00Z");
    private static final String SUBJECT = "3.4 버전 「긴 나날의 끝자락」 업데이트 공지";
    private static final String BODY = """
            To. 로프꾼
            [업데이트 시작 시간]
            2026/12/02 07:00(KST)
            예상 소요 시간: 5시간
            [보상 설명]
            • 서버 점검 업데이트 보상
            보상 내용: 폴리크롬x300
            보상 대상: 2026/12/02 07:00(KST) 전까지 로프넷 Lv.≥4를 달성한 로프꾼
            ※수령 기간은 3.4 버전 종료 전까지이며, 3.4 버전 종료 시각은 2027/01/13 07:00(KST)입니다.
            • 문제 수정 보상
            보상 내용: 폴리크롬x300
            보상은 2027/01/01 24:59(KST) 전까지 로그인하여 수령해 주세요.
            """;

    @Test
    void onlyTheUpdateNoticeCounts() {
        assertThat(READER.updateVersion(SUBJECT)).isEqualTo(304);
        assertThat(READER.updateVersion("3.10 버전 「이름」 업데이트 공지 ")).isEqualTo(310);
        for (String other : new String[] { "3.4 버전 「긴 나날의 끝자락」 사전 다운로드 오픈 & 업데이트 알림", "3.4 버전 발견한 문제 및 게임 최적화 (업데이트 중)",
                "「뛰어난 파트너」 업데이트 안내", "3.4 버전 「상점」 업데이트 안내", "", null }) {
            assertThat(READER.updateVersion(other)).isEqualTo(-1);
        }
        assertThat(READER.previewVersion(SUBJECT)).isEqualTo(-1);
    }

    @Test
    void readsTheStartTheStatedEndAndTheRewards() {
        GameVersion version = READER.read(SUBJECT, BODY, POSTED);

        assertThat(version.number()).isEqualTo(304);
        assertThat(version.name()).isEqualTo("긴 나날의 끝자락");
        assertThat(version.startsAt()).isEqualTo(Instant.parse("2026-12-01T22:00:00Z"));
        // "보상 대상: … 전까지"의 시각이 아니라 "종료 시각" 뒤의 시각
        assertThat(version.endsAt()).isEqualTo(Instant.parse("2027-01-12T22:00:00Z"));
        assertThat(version.rewards()).containsExactly(new GameVersion.Reward("서버 점검 업데이트 보상", 300), new GameVersion.Reward("문제 수정 보상", 300));
    }

    @Test
    void doubtsOddTimesAndSurvivesOddBodies() {
        // 끝이 터무니없으면 모르는 것으로
        assertThat(READER.read(SUBJECT, BODY.replace("2027/01/13 07:00(KST)", "2029/01/13 07:00(KST)"), POSTED).endsAt()).isNull();
        assertThat(READER.read(SUBJECT, BODY.replace("3.4 버전 종료 시각은 2027/01/13 07:00(KST)입니다.", ""), POSTED).endsAt()).isNull();
        // 시작이 올라온 때와 동떨어졌거나 없으면 읽지 않는다
        assertThat(READER.read(SUBJECT, BODY, POSTED.plusSeconds(30 * 86_400))).isNull();
        assertThat(READER.read(SUBJECT, BODY.replace("2026/12/02 07:00(KST)\n", "2026/13/45 07:00(KST)\n"), POSTED)).isNull();
        assertThat(READER.read(SUBJECT, "", POSTED)).isNull();
        assertThat(READER.read(SUBJECT, null, POSTED)).isNull();
        assertThat(READER.read("다른 글", BODY, POSTED)).isNull();
        assertThat(READER.read(SUBJECT, "x".repeat(3_000_000), POSTED)).isNull();
        // 보상 숫자가 이상하면 그 보상만 뺀다
        assertThat(READER.read(SUBJECT, BODY.replace("폴리크롬x300", "폴리크롬x999999"), POSTED).rewards()).isEmpty();
    }
}
