package io.github.mb8019.warpluck.endgame;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class StarRailEndgameTest {

    /** 실제 HoYoLAB 공지를 줄여 둔 자료 (src/test/resources/endgame, 2026-11-11에 받은 것) */
    static String fixture(String name) {
        try {
            return Files.readString(Path.of("src/test/resources/endgame", name), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static List<EndgameSchedule.Season> seasonsOf(String postId) {
        JsonNode post = JsonMapper.shared().readTree(fixture("post-" + postId + ".json")).path("data").path("post").path("post");
        return StarRailEndgame.seasons(post.path("content").asString(), Instant.ofEpochSecond(post.path("created_at").asLong()));
    }

    @Test
    void readsTheSeasonsOfTheLatestUpdateNotice() {
        // 4.7: 서버 시간(UTC+8) 04:00 = 한국 시간 05:00, 끝 03:59는 그 분이 끝나는 04:00까지
        assertThat(seasonsOf("47394097"))
                .extracting(EndgameSchedule.Season::mode, EndgameSchedule.Season::title, EndgameSchedule.Season::name,
                        EndgameSchedule.Season::startsAt, EndgameSchedule.Season::endsAt)
                .containsExactly(
                        // 이상 중재는 날짜 없이 테마만: 공지가 올라온 때부터, 끝은 서비스가 정한다
                        tuple("aa", "이상 중재", "히든 스테이지", Instant.ofEpochSecond(1794351603), null),
                        tuple("as", "종말의 환영", "항법과 어둠", Instant.parse("2026-11-15T20:00:00Z"), Instant.parse("2026-12-27T20:00:00Z")),
                        tuple("pf", "허구 이야기", "허구의 이치화", Instant.parse("2026-11-29T20:00:00Z"), Instant.parse("2027-01-10T20:00:00Z")),
                        tuple("moc", "혼돈의 기억", "칠흑의 잔음", Instant.parse("2026-12-13T20:00:00Z"), Instant.parse("2027-01-24T20:00:00Z")));
    }

    @Test
    void seasonThatOpensWithTheUpdateStartsWhenTheNoticeWasPosted() {
        // 4.6: "4.6 버전 업데이트 후 ~ 2026/11/02 03:59" 는 공지가 올라온 때(업데이트가 끝난 때)부터
        List<EndgameSchedule.Season> seasons = seasonsOf("46861607");
        assertThat(seasons).extracting(EndgameSchedule.Season::name).containsExactly("낙엽귀근", "내세로의 도하", "지배와 망각", "취상 작문", "적자생존");
        assertThat(seasons.get(1).startsAt()).isEqualTo(Instant.ofEpochSecond(1790550006));
        assertThat(seasons.get(1).endsAt()).isEqualTo(Instant.parse("2026-11-01T20:00:00Z"));
        assertThat(seasons.get(4).startsAt()).isEqualTo(Instant.parse("2026-11-01T20:00:00Z"));
        assertThat(seasons.get(4).endsAt()).isEqualTo(Instant.parse("2026-12-13T20:00:00Z"));
    }

    @Test
    void eachTimeKeepsItsOwnTimeZone() {
        // 4.4: "2026/08/17 04:00 (서버 시간) ~ 2026/09/28 07:00 (한국 시간)" — 설명 문단의 「혼돈의 기억•폭풍 소탕」은 기수로 읽지 않는다
        List<EndgameSchedule.Season> seasons = seasonsOf("45851903");
        assertThat(seasons).extracting(EndgameSchedule.Season::name).containsExactly("속세의 두루마리", "창날과 기사", "허구 비즈니스", "폭풍 소탕");
        assertThat(seasons.get(3).startsAt()).isEqualTo(Instant.parse("2026-08-16T20:00:00Z"));
        assertThat(seasons.get(3).endsAt()).isEqualTo(Instant.parse("2026-09-27T22:00:00Z"));
    }

    @Test
    void periodFormats() {
        Instant posted = Instant.parse("2026-09-27T03:00:00Z");
        assertThat(StarRailEndgame.period("2026/11/16 04:00 ~ 2026/12/28 03:59 (서버 시간)", posted))
                .containsExactly(Instant.parse("2026-11-15T20:00:00Z"), Instant.parse("2026-12-27T20:00:00Z"));
        assertThat(StarRailEndgame.period("2026/11/16 05:00 ~ 2026/12/28 04:59 (한국 시간)", posted))
                .containsExactly(Instant.parse("2026-11-15T20:00:00Z"), Instant.parse("2026-12-27T20:00:00Z"));
        // 시간대가 없으면 서버 시간
        assertThat(StarRailEndgame.period("2026/11/16 04:00 ~ 2026/12/28 03:59", posted)[0]).isEqualTo(Instant.parse("2026-11-15T20:00:00Z"));
        assertThat(StarRailEndgame.period("4.7 버전 업데이트 이후 ~ 2026/12/28 03:59 (서버 시간)", posted)[0]).isEqualTo(posted);
        assertThat(StarRailEndgame.period("곧 공개 ~ 미정", posted)).isNull();
        assertThat(StarRailEndgame.period("2026/13/40 04:00 ~ 2026/12/28 03:59", posted)).isNull();
        assertThat(StarRailEndgame.period("2026/11/16 04:00 부터", posted)).isNull();
    }

    @Test
    void picksOnlyVersionUpdateNotices() {
        assertThat(StarRailEndgame.isUpdateNotice("4.7 버전 「지금, 뭇별을 웃음으로」 버전 업데이트 안내")).isTrue();
        assertThat(StarRailEndgame.isUpdateNotice("「차분화 우주•낙원 만필」 4.5 버전 업데이트 안내")).isFalse();
        assertThat(StarRailEndgame.isUpdateNotice("4.7 버전 업데이트 점검 예고")).isFalse();
        assertThat(StarRailEndgame.isUpdateNotice("4.7 버전 이벤트 워프 (1)")).isFalse();
        assertThat(StarRailEndgame.isUpdateNotice(null)).isFalse();
    }

    @Test
    void arbitrationThemeLine() {
        Instant posted = Instant.parse("2026-12-22T23:00:00Z");
        assertThat(StarRailEndgame.seasons("<p>이번 회차 테마: 「이상 중재•새 무대」</p>", posted))
                .containsExactly(new EndgameSchedule.Season("aa", "이상 중재", "새 무대", posted, null));
        // 괄호·쌍점 모양이 조금 달라도
        assertThat(StarRailEndgame.seasons("<p>이번 회차 테마：이상 중재 · 두 번째</p>", posted)).extracting(EndgameSchedule.Season::name).containsExactly("두 번째");
        // 첫 테마만, 설명 문장 속 「이상 중재」는 기수가 아니다
        assertThat(StarRailEndgame.seasons("<p>「이상 중재」 고난도 도전 콘텐츠는 버전에 따라 업데이트되며</p><p>이번 회차 테마: 「이상 중재•첫째」</p>"
                + "<p>이번 회차 테마: 「이상 중재•둘째」</p>", posted)).extracting(EndgameSchedule.Season::name).containsExactly("첫째");
        // 공지 시각을 모르면 읽지 않는다
        assertThat(StarRailEndgame.seasons("<p>이번 회차 테마: 「이상 중재•새 무대」</p>", null)).isEmpty();
        assertThat(StarRailEndgame.seasons("<p>이번 회차 테마: 「이상 중재•」</p>", posted)).isEmpty();
    }

    @Test
    void maintenancePreviewGivesTheNextUpdateTime() {
        // 실제 4.7 점검 예고: content는 언어 이름뿐이고 글은 structured_content에 있다. 사전 다운로드 시각(11/09 15:00)은 빼고 점검 시각만
        JsonNode post = JsonMapper.shared().readTree(fixture("post-47375930.json")).path("data").path("post").path("post");
        assertThat(post.path("content").asString()).isEqualTo("ko-kr");
        String text = StarRailEndgame.deltaText(post.path("structured_content").asString());
        assertThat(StarRailEndgame.maintenanceStart(text)).isEqualTo(Instant.parse("2026-11-10T22:00:00Z"));
        assertThat(StarRailEndgame.isMaintenanceNotice(post.path("subject").asString())).isTrue();
        assertThat(StarRailEndgame.version(post.path("subject").asString())).isEqualTo(407);

        // "업데이트 시간" 아래 줄만 있어도, 서버 시간이어도
        assertThat(StarRailEndgame.maintenanceStart("▌ 업데이트 시간\n2026/12/23 06:00 (서버 시간)에 시작되며 예상 소요 시간은 5시간입니다."))
                .isEqualTo(Instant.parse("2026-12-22T22:00:00Z"));
        assertThat(StarRailEndgame.maintenanceStart("4.8 버전 사전 다운로드가 2026/12/21 15:00 (한국 시간)에 오픈됩니다.")).isNull();
        assertThat(StarRailEndgame.maintenanceStart(null)).isNull();
        assertThat(StarRailEndgame.deltaText("not json")).isEmpty();
        assertThat(StarRailEndgame.deltaText("[{\"insert\":{\"image\":\"x\"}},{\"insert\":\"글\"}]")).isEqualTo("글");
        assertThat(StarRailEndgame.isMaintenanceNotice("4.7 버전 「지금, 뭇별을 웃음으로」 버전 업데이트 안내")).isFalse();
        assertThat(StarRailEndgame.version("4.10 버전 업데이트 점검 예고")).isEqualTo(410);
        assertThat(StarRailEndgame.version("Fate[UBW] 콜라보 업데이트 공지")).isEqualTo(-1);
    }

    @Test
    void oddContentReadsNothing() {
        assertThat(StarRailEndgame.seasons(null, Instant.EPOCH)).isEmpty();
        assertThat(StarRailEndgame.seasons("<p>혼돈의 기억•끝</p>", Instant.EPOCH)).isEmpty();
        // 끝이 시작보다 빠르면 버린다
        assertThat(StarRailEndgame.seasons("<p>혼돈의 기억•거꾸로</p><p>2026/12/14 04:00 ~ 2026/11/02 03:59</p>", Instant.EPOCH)).isEmpty();
        assertThat(StarRailEndgame.seasons("<p>허구 이야기&nbsp;•&nbsp;이름</p><p>2026/11/30&nbsp;04:00 ~ 2027/01/11 03:59 (서버 시간)</p>", Instant.EPOCH))
                .extracting(EndgameSchedule.Season::name).containsExactly("이름");
    }
}
