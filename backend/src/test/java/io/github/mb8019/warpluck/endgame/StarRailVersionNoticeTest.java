package io.github.mb8019.warpluck.endgame;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.time.Instant;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class StarRailVersionNoticeTest {

    private static StarRailVersion versionOf(String postId) {
        JsonNode post = JsonMapper.shared().readTree(StarRailEndgameTest.fixture("version-" + postId + ".json")).path("data").path("post").path("post");
        return StarRailVersionNotice.read(post.path("subject").asString(), post.path("content").asString(),
                Instant.ofEpochSecond(post.path("created_at").asLong()));
    }

    @Test
    void readsThePeriodAndTheRewardsWrittenInTheNotice() {
        // 4.7: 2026/11/11 07:00 (한국 시간)에 점검 시작, 버전 기간은 2026/12/23 07:00 (한국 시간)까지
        StarRailVersion version = versionOf("47394097");
        assertThat(version.number()).isEqualTo(407);
        assertThat(version.label()).isEqualTo("4.7");
        assertThat(version.name()).isEqualTo("지금, 뭇별을 웃음으로");
        assertThat(version.startsAt()).isEqualTo(Instant.parse("2026-11-10T22:00:00Z"));
        assertThat(version.endsAt()).isEqualTo(Instant.parse("2026-12-22T22:00:00Z"));
        assertThat(version.rewards()).extracting(StarRailVersion.Reward::label, StarRailVersion.Reward::jade)
                .containsExactly(tuple("서버 점검 보상", 300), tuple("문제수정 보상", 300));
        // 「아하의 은총」: 누적 출석체크 시 「별의 궤도 전용티켓」*20 (만상의 하모니의 "전용티켓 또는 코스튬 초대장을 누적 소모"는 세지 않는다)
        assertThat(version.loginTickets()).isEqualTo(20);
    }

    @Test
    void readsOlderNoticesTheSameWay() {
        // 4.6: 별의 선물 "7일 출석체크를 하면 총 별의 궤도 전용티켓*10"
        StarRailVersion earlier = versionOf("46861607");
        assertThat(earlier.label()).isEqualTo("4.6");
        assertThat(earlier.name()).isEqualTo("달 뜨기 전, 괴수와 춤을");
        assertThat(earlier.startsAt()).isEqualTo(Instant.parse("2026-09-27T22:00:00Z"));
        assertThat(earlier.endsAt()).isEqualTo(Instant.parse("2026-11-10T22:00:00Z"));
        assertThat(earlier.rewards()).extracting(StarRailVersion.Reward::jade).containsExactly(300, 300);
        assertThat(earlier.loginTickets()).isEqualTo(10);

        // 4.4: 콜라보 광추 이벤트의 "전용티켓 200장을 누적 소모"는 출석 보상이 아니다
        StarRailVersion collab = versionOf("45851903");
        assertThat(collab.label()).isEqualTo("4.4");
        assertThat(collab.startsAt()).isEqualTo(Instant.parse("2026-07-14T22:00:00Z"));
        assertThat(collab.endsAt()).isEqualTo(Instant.parse("2026-08-25T22:00:00Z"));
        assertThat(collab.loginTickets()).isEqualTo(10);
    }

    @Test
    void fallsBackWhenTheNoticeSaysLess() {
        Instant posted = Instant.parse("2027-02-03T03:00:00Z");
        // 기간도 점검 시각도 없으면: 공지가 올라온 때부터, 끝은 모름
        StarRailVersion bare = StarRailVersionNotice.read("4.9 버전 「이름」 버전 업데이트 안내", "<p>안녕하세요</p>", posted);
        assertThat(bare.startsAt()).isEqualTo(posted);
        assertThat(bare.endsAt()).isNull();
        assertThat(bare.rewards()).isEmpty();
        assertThat(bare.loginTickets()).isZero();

        // 보상 제목만 있고 양이 없거나, 양이 터무니없으면 읽지 않는다. 끝이 시작보다 이르면 믿지 않는다
        StarRailVersion odd = StarRailVersionNotice.read("4.9 버전 「이름」 버전 업데이트 안내",
                "<p>4.9 버전 기간은 4.9 버전 업데이트 후 ~ 2026/01/01 07:00 (한국 시간)입니다.</p><p>● 서버 점검 보상</p><p>보상 대상: 모두</p><p>다음 줄</p>"
                        + "<p>보상 내용: 성옥*300</p><p>문제수정 보상</p><p>보상 내용: 성옥*999999</p>"
                        + "<p>매일 출석체크를 하면 별의 궤도 전용티켓*999를 드려요</p>",
                posted);
        assertThat(odd.endsAt()).isNull();
        assertThat(odd.rewards()).isEmpty();
        assertThat(odd.loginTickets()).isZero();

        // 점검 시각이 공지보다 늦게 읽히면(다른 글의 시각) 공지가 올라온 때로 본다
        StarRailVersion late = StarRailVersionNotice.read("4.9 버전 「이름」 버전 업데이트 안내",
                "<p>■ 업데이트 시간</p><p>2027/03/01 07:00 (한국 시간)에 시작되며 예상 소요 시간은 5시간입니다.</p>", posted);
        assertThat(late.startsAt()).isEqualTo(posted);

        // 버전 업데이트 안내가 아닌 제목
        assertThat(StarRailVersionNotice.read("「차분화 우주•낙원 만필」 4.5 버전 업데이트 안내", "<p>글</p>", posted)).isNull();
        assertThat(StarRailVersionNotice.read(null, "<p>글</p>", posted)).isNull();
    }
}
