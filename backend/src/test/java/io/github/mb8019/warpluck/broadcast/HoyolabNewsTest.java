package io.github.mb8019.warpluck.broadcast;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

class HoyolabNewsTest {

    private static List<HoyolabNews.Post> posts(String game) {
        List<HoyolabNews.Post> out = new ArrayList<>(HoyolabNews.posts(Fixtures.json("hoyolab-" + game + "-1.json")));
        out.addAll(HoyolabNews.posts(Fixtures.json("hoyolab-" + game + "-2.json")));
        return out;
    }

    private static HoyolabNews.Post post(String id, String subject, String desc, String postedAt) {
        return new HoyolabNews.Post(id, subject, desc, Instant.parse(postedAt));
    }

    @Test
    void picksGenshinVersionBroadcasts() {
        assertThat(HoyolabNews.broadcasts("genshin", posts("genshin")))
                .extracting(Broadcast::id, Broadcast::title, Broadcast::startsAt, Broadcast::noticeUrl)
                .containsExactly(
                        tuple("genshin-7.2", "7.2 버전 특별 방송", Instant.parse("2026-10-23T12:00:00Z"), "https://www.hoyolab.com/article/47151000"),
                        tuple("genshin-7.1", "7.1 버전 특별 방송", Instant.parse("2026-09-12T12:00:00Z"), "https://www.hoyolab.com/article/46604275"));
    }

    @Test
    void picksStarRailPreviewsButNotTheRecapsOrOtherShows() {
        // "4.7 프리뷰 스페셜 프로그램 정보"(끝난 뒤 요약), 2차 창작·경기 방송은 빠진다
        assertThat(HoyolabNews.broadcasts("starrail", posts("starrail")))
                .extracting(Broadcast::id, Broadcast::title, Broadcast::startsAt)
                .containsExactly(
                        tuple("starrail-4.7", "4.7 버전 「지금, 뭇별을 웃음으로」 프리뷰 스페셜 프로그램", Instant.parse("2026-10-30T11:30:00Z")),
                        tuple("starrail-4.6", "4.6 버전 「달 뜨기 전, 괴수와 춤을」 프리뷰 스페셜 프로그램", Instant.parse("2026-09-20T11:30:00Z")),
                        tuple("starrail-4.5", "4.5 버전 「천성에 던진 승부수」 프리뷰 스페셜 프로그램", Instant.parse("2026-08-14T11:30:00Z")));
    }

    @Test
    void mergesZzzNoticesPerVersionAndFallsBackToTheOneHourNotice() {
        List<Broadcast> zzz = HoyolabNews.broadcasts("zzz", posts("zzz"));
        assertThat(zzz)
                .extracting(Broadcast::id, Broadcast::title, Broadcast::startsAt, Broadcast::noticeUrl)
                .containsExactly(
                        // 3.3: 시각을 적은 예고(46972907)를 쓴다 ("앞으로 1시간!"이 더 나중이어도)
                        tuple("zzz-3.3", "3.3 버전 「다시 하늘을 향해」 특별 방송", Instant.parse("2026-10-09T11:30:00Z"), "https://www.hoyolab.com/article/46972907"),
                        // 3.2: 예고가 목록 밖이라 "앞으로 1시간!"(10:30:05 올림)으로 11:30
                        tuple("zzz-3.2", "3.2 버전 「그녀들의 숨겨진 과거」 특별 방송", Instant.parse("2026-08-28T11:30:00Z"), "https://www.hoyolab.com/article/46484924"));
    }

    @Test
    void followsAPostponement() {
        List<HoyolabNews.Post> posts = List.of(
                post("1", "원신 | 7.3 버전 특별 방송 예고", "특별 방송이 2026년 12월 4일 21:00(한국 시간)에 진행될 예정이야!", "2026-12-02T04:00:00Z"),
                post("2", "원신 | 7.3 버전 특별 방송 일정 연기 안내", "기존 2026년 12월 4일 21:00에서 2026년 12월 5일 21:00(한국 시간)으로 연기되었습니다.",
                        "2026-12-03T04:00:00Z"));
        assertThat(HoyolabNews.broadcasts("genshin", posts)).singleElement()
                .satisfies(b -> {
                    assertThat(b.startsAt()).isEqualTo("2026-12-05T12:00:00Z");
                    assertThat(b.noticeUrl()).endsWith("/2");
                });

        // 새 시각 없이 연기되면 시각을 모르는 것으로 둔다 (예전 시각에 알리지 않는다)
        List<HoyolabNews.Post> undecided = List.of(posts.getFirst(),
                post("3", "원신 | 7.3 버전 특별 방송 일정 연기 안내", "방송 일정은 추후 다시 안내해 드리겠습니다.", "2026-12-03T04:00:00Z"));
        assertThat(HoyolabNews.broadcasts("genshin", undecided)).singleElement()
                .satisfies(b -> {
                    assertThat(b.startsAt()).isNull();
                    assertThat(b.title()).isEqualTo("7.3 버전 특별 방송");
                });
    }

    @Test
    void ignoresNamesInBracketsAndOddDates() {
        List<HoyolabNews.Post> posts = List.of(
                // 버전 이름에 "정보"가 있어도 빠지지 않는다
                post("1", "〈젠레스 존 제로〉 3.4 버전 「정보의 바다」 특별 방송 예고", "11월 20일 20:30(KST)에 시작됩니다!", "2026-11-16T04:00:00Z"),
                // 공지보다 한참 전 날짜는 방송 시각이 아니다
                post("2", "〈젠레스 존 제로〉 3.5 버전 특별 방송 예고", "지난 2025년 1월 1일 20:00 방송에 이어", "2026-11-16T04:00:00Z"),
                // 버전이 없는 방송, 이벤트·리딤 공지는 빠진다
                post("3", "〈젠레스 존 제로〉 특별 방송 예고", "11월 20일 20:30(KST)", "2026-11-16T04:00:00Z"),
                post("4", "〈젠레스 존 제로〉 3.4 버전 특별 방송 리딤코드 안내", "11월 20일 20:30(KST)", "2026-11-20T12:00:00Z"));
        assertThat(HoyolabNews.broadcasts("zzz", posts))
                .extracting(Broadcast::id, Broadcast::title, Broadcast::startsAt)
                .containsExactlyInAnyOrder(
                        tuple("zzz-3.4", "3.4 버전 「정보의 바다」 특별 방송", Instant.parse("2026-11-20T11:30:00Z")),
                        tuple("zzz-3.5", "3.5 버전 특별 방송", null));
    }

    @Test
    void keepsTheLatestFew() {
        List<HoyolabNews.Post> posts = new ArrayList<>();
        for (int minor = 0; minor < 7; minor++) {
            posts.add(post(String.valueOf(minor + 1), "원신 | 6." + minor + " 버전 특별 방송 예고", "2026년 3월 1일 21:00(한국 시간)",
                    Instant.parse("2026-02-27T04:00:00Z").plusSeconds(minor * 86400L * 40).toString()));
        }
        assertThat(HoyolabNews.broadcasts("genshin", posts)).extracting(Broadcast::id)
                .containsExactly("genshin-6.6", "genshin-6.5", "genshin-6.4", "genshin-6.3");
    }

    @Test
    void readsTheWatchLinkFromTheFullPost() {
        // 스타레일: 유튜브 라이브 주소(트위치보다 먼저), 원신: HoYoverse 단축 주소, 젠레스: 채널
        assertThat(HoyolabNews.watchUrl(Fixtures.json("post-47210911.json"))).isEqualTo("https://www.youtube.com/live/ODRQ2MXjKTY");
        assertThat(HoyolabNews.watchUrl(Fixtures.json("post-47151000.json"))).isEqualTo("https://hoyo.link/ytTbjVVwf");
        assertThat(HoyolabNews.watchUrl(Fixtures.json("post-46972907.json"))).isEqualTo("https://www.youtube.com/@ZZZ_KO");
        assertThat(HoyolabNews.isPost(Fixtures.json("post-46972907.json"))).isTrue();
        assertThat(HoyolabNews.isPost(JsonMapper.shared().readTree("{\"retcode\":-1,\"data\":null}"))).isFalse();
        assertThat(HoyolabNews.watchUrl(null)).isNull();
    }

    @Test
    void rejectsFailedOrOddLists() {
        assertThat(HoyolabNews.posts(JsonMapper.shared().readTree("{\"retcode\":-100,\"message\":\"x\"}"))).isNull();
        assertThat(HoyolabNews.posts(JsonMapper.shared().readTree("{\"retcode\":0,\"data\":{}}"))).isNull();
        assertThat(HoyolabNews.posts(null)).isNull();
        assertThat(HoyolabNews.posts(JsonMapper.shared().readTree(
                "{\"retcode\":0,\"data\":{\"list\":[{\"post\":{\"post_id\":\"../1\",\"created_at\":1}},{\"post\":{\"post_id\":\"2\",\"created_at\":0}}]}}")))
                .isEmpty();
        assertThat(HoyolabNews.nextPage(Fixtures.json("hoyolab-genshin-1.json"))).isEqualTo("50");
        assertThat(HoyolabNews.nextPage(JsonMapper.shared().readTree("{\"data\":{\"is_last\":true,\"last_id\":\"50\"}}"))).isNull();
    }
}
