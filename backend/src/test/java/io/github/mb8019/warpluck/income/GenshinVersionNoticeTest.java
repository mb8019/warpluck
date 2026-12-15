package io.github.mb8019.warpluck.income;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class GenshinVersionNoticeTest {

    private static final GenshinVersionNotice READER = new GenshinVersionNotice();

    private static JsonNode post(int id) {
        try (InputStream in = GenshinVersionNoticeTest.class.getClassLoader().getResourceAsStream("income/genshin-post-" + id + ".json")) {
            return JsonMapper.shared().readTree(in.readAllBytes()).path("data").path("post").path("post");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static GameVersion read(int id) {
        JsonNode post = post(id);
        return READER.read(post.path("subject").asString(""), post.path("content").asString(""), Instant.ofEpochSecond(post.path("created_at").asLong()));
    }

    @Test
    void readsTheStartTheNameAndTheRewards() {
        GameVersion version = read(47306125);
        assertThat(version.number()).isEqualTo(702);
        assertThat(version.label()).isEqualTo("7.2");
        assertThat(version.name()).isEqualTo("종말의 서막");
        // 2026/11/04 06:00 (UTC+8)
        assertThat(version.startsAt()).isEqualTo(Instant.parse("2026-11-03T22:00:00Z"));
        assertThat(version.endsAt()).isNull();
        assertThat(version.rewards()).containsExactly(new GameVersion.Reward("서버 점검 업데이트 보상", 300), new GameVersion.Reward("문제 수정 보상", 300));
    }

    @Test
    void readsATitleWithTheNameFirst() {
        GameVersion version = read(46791577);
        assertThat(version.label()).isEqualTo("7.1");
        assertThat(version.name()).isEqualTo("죽음의 진혼곡");
        assertThat(version.startsAt()).isEqualTo(Instant.parse("2026-09-22T22:00:00Z"));
        assertThat(read(46233468).startsAt()).isEqualTo(Instant.parse("2026-08-11T22:00:00Z"));
    }

    @Test
    void readsWhenTheNextVersionStartsFromThePreview() {
        JsonNode post = post(47787792);
        assertThat(READER.previewVersion(post.path("subject").asString(""))).isEqualTo(703);
        assertThat(READER.previewStart(post.path("content").asString(""))).isEqualTo(Instant.parse("2026-12-15T22:00:00Z"));
    }

    @Test
    void tellsTheNoticesApart() {
        assertThat(READER.updateVersion("7.2 버전 「종말의 서막」 업데이트 안내")).isEqualTo(702);
        assertThat(READER.updateVersion("「죽음의 진혼곡」 7.1 버전 업데이트 안내")).isEqualTo(701);
        assertThat(READER.updateVersion("7.2 버전 발견한 오류 & 업데이트 공지")).isEqualTo(-1);
        assertThat(READER.updateVersion("7.3 버전 업데이트 점검 예고")).isEqualTo(-1);
        assertThat(READER.updateVersion("〈원신〉 7.0 버전 디바이스 요구 사양에 대한 사전 안내")).isEqualTo(-1);
        // 번호가 없는 버전 이름("여덟 번째 달")은 읽지 않는다
        assertThat(READER.updateVersion("「여름! 귀향?」「여덟 번째 달」 버전 업데이트 안내")).isEqualTo(-1);
        assertThat(READER.updateVersion(null)).isEqualTo(-1);
        assertThat(READER.previewVersion("7.3 버전 업데이트 점검 예고")).isEqualTo(703);
        assertThat(READER.previewVersion("7.3 버전 이벤트 기원 알림 제1회")).isEqualTo(-1);
    }

    @Test
    void refusesWhatItCannotRead() {
        String subject = "7.9 버전 「이름」 업데이트 안내";
        Instant posted = Instant.parse("2026-11-03T23:00:00Z");
        assertThat(READER.read(subject, "<p>시간은 나중에 알려 드려요</p>", posted)).isNull();
        assertThat(READER.read(subject, null, posted)).isNull();
        assertThat(READER.read(subject, "<p>2026/11/04 06:00 (UTC+8) 시작</p>", null)).isNull();
        assertThat(READER.read("다른 공지", "<p>2026/11/04 06:00 (UTC+8) 시작</p>", posted)).isNull();
        // 달력에 없는 날, 올라온 때와 동떨어진 시각
        assertThat(READER.read(subject, "<p>2026/13/45 06:00 (UTC+8) 시작</p>", posted)).isNull();
        assertThat(READER.read(subject, "<p>2027/11/04 06:00 (UTC+8) 시작</p>", posted)).isNull();
        assertThat(READER.read(subject, "<p>2026/11/04 06:00 (UTC+8) 시작</p>" + "가".repeat(2_000_001), posted)).isNull();
        // 터무니없는 보상은 빼고, 같은 보상은 한 번만
        GameVersion odd = READER.read(subject, "<p>서버 점검 업데이트 보상: 원석x999999</p><p>문제 수정 보상: 원석x300</p><p>문제 수정 보상: 원석x300</p>"
                + "<p>2026/11/04 06:00 (UTC+8) 시작, 예상 소요 시간: 5시간</p>", posted);
        assertThat(odd.rewards()).containsExactly(new GameVersion.Reward("문제 수정 보상", 300));
        assertThat(READER.previewStart("<p>곧 점검해요</p>")).isNull();
        assertThat(READER.previewStart(null)).isNull();
    }
}
