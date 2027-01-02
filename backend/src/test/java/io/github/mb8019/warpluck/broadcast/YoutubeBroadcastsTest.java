package io.github.mb8019.warpluck.broadcast;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

import io.github.mb8019.warpluck.notify.YoutubeFeed;

class YoutubeBroadcastsTest {

    private static YoutubeFeed.Video video(String id, String title) {
        return new YoutubeFeed.Video(id, title, Instant.parse("2026-10-29T02:25:00Z"), false, null);
    }

    private static List<YoutubeBroadcasts.Candidate> pick(String source, YoutubeFeed.Video... videos) {
        return YoutubeBroadcasts.candidates(source, List.of(videos));
    }

    @Test
    void wuwaVersionBroadcasts() {
        // 한국 공식 채널 라이브 목록의 실제 제목 (2026-11-06. 하이라이트·2.0 제목은 규칙을 보려고 만든 것)
        assertThat(pick("wuwa",
                video("Ic8dDOPKdlE", "『명조:워더링 웨이브』 3.8 버전 프리뷰 특별 방송"),
                video("aaaaaaaaaaa", "｢여우를 소환하는 법｣ #명조 #명조워더링웨이브 #여우의별자리"),
                video("nMa_e5ChL6w", "『명조:워더링 웨이브』 3.7 버전 프리뷰 특별 방송"),
                video("bbbbbbbbbbb", "『명조:워더링 웨이브』 3.0 버전 업데이트 카운트다운 라이브"),
                video("ccccccccccc", "『명조:워더링 웨이브』 2.6 버전이 곧 업데이트됩니다!"),
                video("ddddddddddd", "『명조:워더링 웨이브』 1.3 버전 검은 해안 특별 통신"),
                video("eeeeeeeeeee", "『명조:워더링 웨이브』 3.6 버전 프리뷰 특별 방송 하이라이트"),
                video("fffffffffff", "『명조:워더링 웨이브』 2.0 버전 특별 방송"),
                // 같은 버전이 또 오면 먼저(최신) 것만
                video("ggggggggggg", "『명조:워더링 웨이브』 3.7 버전 프리뷰 특별 방송")))
                .extracting(YoutubeBroadcasts.Candidate::videoId, YoutubeBroadcasts.Candidate::version, YoutubeBroadcasts.Candidate::title)
                .containsExactly(tuple("Ic8dDOPKdlE", "3.8", "3.8 버전 프리뷰 특별 방송"), tuple("nMa_e5ChL6w", "3.7", "3.7 버전 프리뷰 특별 방송"),
                        tuple("fffffffffff", "2.0", "2.0 버전 프리뷰 특별 방송"));
    }

    @Test
    void hoyoverseKoreanChannels() {
        // 원신·스타레일·젠레스 한국 공식 채널의 실제 제목 (2026-11-05)
        assertThat(pick("genshin",
                video("aaaaaaaaaa1", "원신｜7.2 버전 특별 방송"),
                video("aaaaaaaaaa2", "원신 | 특별 라디오 시즌4"),
                video("aaaaaaaaaa3", "원신｜「여덟 번째 달」 버전 특별 방송"),
                video("aaaaaaaaaa4", "원신｜7.3 버전 특별 방송 예고 PV"),
                video("aaaaaaaaaa5", "원신｜7.1 버전 특별 방송")))
                .extracting(YoutubeBroadcasts.Candidate::version, YoutubeBroadcasts.Candidate::title)
                .containsExactly(tuple("7.2", "7.2 버전 특별 방송"), tuple("7.1", "7.1 버전 특별 방송"));
        assertThat(pick("starrail",
                video("bbbbbbbbbb1", "〈붕괴: 스타레일〉 4.7 버전 「지금, 뭇별을 웃음으로」 프리뷰 스페셜 프로그램"),
                video("bbbbbbbbbb2", "「2026 스타레일의 기묘한 밤」 온라인 음악 공연 라이브 스트리밍"),
                video("bbbbbbbbbb3", "4.2 버전 「그리하여, 웃음소리는 멈추지 않으리」 프리뷰 스페셜 프로그램 |〈붕괴: 스타레일〉"),
                video("bbbbbbbbbb4", "〈붕괴: 스타레일〉 1.5 버전 「미리환야담」 프리뷰 스페셜 프로그램 돌아보기")))
                .extracting(YoutubeBroadcasts.Candidate::version, YoutubeBroadcasts.Candidate::title)
                .containsExactly(tuple("4.7", "4.7 버전 「지금, 뭇별을 웃음으로」 프리뷰 스페셜 프로그램"),
                        tuple("4.2", "4.2 버전 「그리하여, 웃음소리는 멈추지 않으리」 프리뷰 스페셜 프로그램"));
        assertThat(pick("zzz",
                video("cccccccccc1", "3.3 버전 PV 「다시 하늘을 향해」 | 젠레스 존 제로"),
                video("cccccccccc2", "〈젠레스 존 제로〉 3.3 버전 「다시 하늘을 향해」 특별 방송"),
                video("cccccccccc3", "구름 위를 걷는 「Bangboo」 | 로스캘리퍼 특별 방송"),
                video("cccccccccc4", "〈젠레스 존 제로〉 「잠 못 드는 밤의 속삭임」 특별 방송")))
                .extracting(YoutubeBroadcasts.Candidate::videoId, YoutubeBroadcasts.Candidate::title)
                .containsExactly(tuple("cccccccccc2", "3.3 버전 「다시 하늘을 향해」 특별 방송"));
    }

    @Test
    void blueArchiveLives() {
        // 한섭 공식 채널 라이브 (버전이 없어서 시각으로 맞춘다). "[블루 아카이브]"는 뗀다
        assertThat(pick("bluearchive-kr",
                video("dddddddddd1", "[블루 아카이브] 키보토스 라이브 ~4.5주년 특별 생방송~"),
                video("dddddddddd2", "[블루 아카이브] 키보토스 라이브 미니! ~생방송~"),
                video("dddddddddd3", "[블루 아카이브] 신규 학생 PV"),
                video("dddddddddd4", "[블루 아카이브] 4.5주년 특별 생방송 하이라이트")))
                .extracting(YoutubeBroadcasts.Candidate::videoId, YoutubeBroadcasts.Candidate::version, YoutubeBroadcasts.Candidate::title)
                .containsExactly(tuple("dddddddddd1", null, "키보토스 라이브 ~4.5주년 특별 생방송~"), tuple("dddddddddd2", null, "키보토스 라이브 미니! ~생방송~"));
        // 일섭은 페스·주년 방송만 (분기 방송·미니 방송은 뺀다)
        assertThat(pick("bluearchive-jp",
                video("eeeeeeeeee1", "ブルアカらいぶ！秋の夜長、いかがおすごしですか？SP"),
                video("eeeeeeeeee2", "ブルーアーカイブ5.5周年生放送 ～これが本当のごー！ごー！！です♪～"),
                video("eeeeeeeeee3", "ブルアカらいぶ！みに♪ ～京都出張編～"),
                video("eeeeeeeeee4", "ブルアカふぇす！～ごー！ごー！！先生♪～ スペシャルステージ Day1"),
                video("eeeeeeeeee5", "夏のブルアカらいぶ！さんしゃいんさまーぱーてぃー！SP"),
                video("eeeeeeeeee6", "【ブルーアーカイブ】ブルアカふぇす！ 告知PV")))
                .extracting(YoutubeBroadcasts.Candidate::videoId)
                .containsExactly("eeeeeeeeee2", "eeeeeeeeee4", "eeeeeeeeee5");
    }

    @Test
    void silverPalaceBroadcasts() {
        // 공식 유튜브(@SilverPalace-Official)의 실제 제목들: Special Preview만 방송이다
        assertThat(YoutubeBroadcasts.candidates("silverpalace", List.of(
                video("RQ8gPbNV74k", "Silver Palace | Official Launch Trailer - The Hour of Unveiling"),
                video("Is9TcB-yKTA", "Silver Palace | Cinderella Character Demo - The Vengeful Ant"),
                video("oreTsIkfwq0", "Silver Palace | Official Launch Special Video - Beyond the Curtain"),
                video("HzGn6Ywz0Sk", "Silver Palace | Official Launch Special Preview"),
                video("Io-wGafft84", "Silver Palace | Version 1.0 Trailer - Burned to Cinders"),
                video("aaaaaaaaaa1", "Silver Palace | Version 1.1 Special Preview"),
                // 빼는 말은 낱말로만 본다: "Demon"은 "Demo"가 아니다
                video("aaaaaaaaaa4", "Silver Palace | Version 1.2 Special Preview - Demon's Banquet"),
                video("aaaaaaaaaa2", "Silver Palace | Version 1.1 Special Preview Highlights"),
                video("aaaaaaaaaa3", "Silver Palace | Version 1.1 Special Preview Trailer"),
                video("GVcOdmRugBk", "Silver Palace | gamescom asia x Thailand Game Show 2026 Highlights"),
                video("8LuWP3_1xC4", "Hidden Pages | The Final Journey Mystery"))))
                .extracting(YoutubeBroadcasts.Candidate::videoId, YoutubeBroadcasts.Candidate::version, YoutubeBroadcasts.Candidate::title)
                .containsExactly(
                        tuple("HzGn6Ywz0Sk", null, "Official Launch Special Preview"),
                        tuple("aaaaaaaaaa1", null, "Version 1.1 Special Preview"),
                        tuple("aaaaaaaaaa4", null, "Version 1.2 Special Preview - Demon's Banquet"));
        assertThat(YoutubeBroadcasts.versioned("silverpalace")).isFalse();
        assertThat(YoutubeBroadcasts.supports("silverpalace")).isTrue();
        // 라이브 탭은 채널이 올린 영어 제목 그대로 받는다
        assertThat(YoutubeBroadcasts.LANGUAGES.get("silverpalace")).startsWith("en-US");
    }

    @Test
    void mapleStoryBroadcasts() {
        // 공식 유튜브(@MapleStoryKR)의 실제 제목들: Maple Now·On Air·쇼케이스만 방송이다
        assertThat(YoutubeBroadcasts.candidates("maplestory", List.of(
                video("3Dv6YPfzog8", "Maple Now | 김창섭 디렉터 (26.11.12)"),
                video("1ddYR2UQtZ8", "2026 WINTER SHOWCASE | SELECTION"),
                video("nuy7q8ie9ow", "메이플스토리 X 블루 아카이브 | 콜라보레이션"),
                video("aaaaaaaaaa1", "2026 MapleStory SUMMER SHOWCASE - OVERDRIVE"),
                video("aaaaaaaaaa2", "Maple On Air | 김창섭 디렉터 (26.04.29)"),
                video("aaaaaaaaaa3", "Maple Now 랜선투어 | 김창섭 디렉터 (26.03.14)"),
                video("aaaaaaaaaa4", "Maple Now 랜선투어 사전답사 | 김창섭 디렉터 (26.03.12)"),
                video("aaaaaaaaaa5", "MAPLESTORY ESCAPE 스케치 영상 | 메이플스토리"),
                video("aaaaaaaaaa6", "Maple Now 하이라이트 | 김창섭 디렉터"))))
                .extracting(YoutubeBroadcasts.Candidate::videoId, YoutubeBroadcasts.Candidate::version, YoutubeBroadcasts.Candidate::title)
                .containsExactly(
                        tuple("3Dv6YPfzog8", null, "Maple Now | 김창섭 디렉터 (26.11.12)"),
                        tuple("aaaaaaaaaa1", null, "2026 MapleStory SUMMER SHOWCASE - OVERDRIVE"),
                        tuple("aaaaaaaaaa2", null, "Maple On Air | 김창섭 디렉터 (26.04.29)"),
                        tuple("aaaaaaaaaa3", null, "Maple Now 랜선투어 | 김창섭 디렉터 (26.03.14)"));
        assertThat(YoutubeBroadcasts.versioned("maplestory")).isFalse();
        assertThat(YoutubeBroadcasts.supports("maplestory")).isTrue();
    }

    @Test
    void lostArkBroadcasts() {
        // 공식 유튜브(@LOSTARK_KR)의 실제 제목들: 대괄호에 Live가 적힌 On Air·로아온·쇼케이스만. 영어 자막·문자중계는 같은 방송이다
        assertThat(YoutubeBroadcasts.candidates("lostark", List.of(
                video("aaaaaaaaaa0", "[공식Live] 2026 로스트아크 윈터 쇼케이스 / LOST ARK WINTER SHOWCASE"),
                video("aaaaaaaaaa1", "[Official Live] [Eng Sub] 2026 LOST ARK WINTER SHOWCASE"),
                video("aaaaaaaaaa2", "[로스트아크] 2026 윈터 쇼케이스 사전 안내"),
                video("aaaaaaaaaa3", "[로스트아크] 4K | 그림자 레이드 '샤르니에' 1월 20일 UPDATE | 2026 WINTER SHOWCASE Official Trailer"),
                video("aaaaaaaaaa4", "[LIVE] 로스트아크 On Air l 2026.11.20 19:00"),
                video("aaaaaaaaaa5", "[Live] 로스트아크 On Air l 2026.10.16 19:00"),
                video("aaaaaaaaaa6", "[공식Live] 2026 로아온 썸머 / 2026 LOA ON SUMMER"),
                video("aaaaaaaaaa7", "[공식Live] [문자중계] 2025 로아온 썸머 / 2025 LOA ON SUMMER - 여름 업데이트 프리뷰"),
                video("aaaaaaaaaa8", "[로스트아크｜OST] 라사모아 (Rasamoa) / LOST ARK Official Soundtrack"))))
                .extracting(YoutubeBroadcasts.Candidate::videoId, YoutubeBroadcasts.Candidate::title)
                .containsExactly(
                        tuple("aaaaaaaaaa0", "2026 로스트아크 윈터 쇼케이스"),
                        tuple("aaaaaaaaaa4", "로스트아크 On Air | 2026.11.20 19:00"),
                        tuple("aaaaaaaaaa5", "로스트아크 On Air | 2026.10.16 19:00"),
                        tuple("aaaaaaaaaa6", "2026 로아온 썸머"));
        assertThat(YoutubeBroadcasts.versioned("lostark")).isFalse();
    }

    @Test
    void skipsShortsOddIdsAndUnknownSources() {
        assertThat(YoutubeBroadcasts.candidates("wuwa", List.of(
                new YoutubeFeed.Video("Ic8dDOPKdlE", "『명조:워더링 웨이브』 3.8 버전 프리뷰 특별 방송", Instant.EPOCH, true, null),
                new YoutubeFeed.Video("../watch", "『명조:워더링 웨이브』 3.8 버전 프리뷰 특별 방송", Instant.EPOCH, false, null),
                new YoutubeFeed.Video("hhhhhhhhhhh", null, Instant.EPOCH, false, null)))).isEmpty();
        assertThat(YoutubeBroadcasts.candidates("limbus", List.of(video("Ic8dDOPKdlE", "『명조:워더링 웨이브』 3.8 버전 프리뷰 특별 방송")))).isEmpty();
        assertThat(YoutubeBroadcasts.supports("ggst")).isFalse();
        assertThat(YoutubeBroadcasts.versioned("bluearchive-kr")).isFalse();
        assertThat(YoutubeBroadcasts.versioned("zzz")).isTrue();
    }

    @Test
    void readsChannelLiveTabWhenRssIsDown() {
        Instant now = Instant.parse("2026-11-05T02:20:00Z");
        List<YoutubeFeed.Video> videos = YoutubeBroadcasts.streamsPage(Fixtures.text("youtube-streams-wuwa.html"), now);
        // 예정된 방송(배지 "Upcoming")만 지금 올린 것으로, 끝난 방송(배지가 길이)은 올린 때를 모르는 것으로
        Instant unknown = YoutubeBroadcasts.UNKNOWN_PUBLISHED;
        assertThat(videos).extracting(YoutubeFeed.Video::id, YoutubeFeed.Video::title, YoutubeFeed.Video::published).containsExactly(
                tuple("Ic8dDOPKdlE", "『명조:워더링 웨이브』 3.8 버전 프리뷰 특별 방송", now),
                tuple("ZrlP-SqEKbE", "[카운트다운 LIVE] 현방 최종장 오픈까지", unknown),
                tuple("nMa_e5ChL6w", "『명조:워더링 웨이브』 3.7 버전 프리뷰 특별 방송", unknown),
                tuple("URrFKyAoPw4", "『명조:워더링 웨이브』 3.6 버전 프리뷰 특별 방송", unknown));
        assertThat(YoutubeBroadcasts.candidates("wuwa", videos)).extracting(YoutubeBroadcasts.Candidate::version).containsExactly("3.8", "3.7", "3.6");
        // 이스케이프된 글자는 풀어서
        assertThat(YoutubeBroadcasts.streamsPage("{\"richItemRenderer\":{\"content\":{\"lockupViewModel\":{\"metadata\":{\"lockupMetadataViewModel\":"
                + "{\"title\":{\"content\":\"[블루 아카이브] 4주년 페스티벌 \\u0026 키보토스 라이브 \\\"현장\\\"\"}}},\"contentId\":\"fQD3WNYD4YA\"}}}", now))
                .extracting(YoutubeFeed.Video::title).containsExactly("[블루 아카이브] 4주년 페스티벌 & 키보토스 라이브 \"현장\"");
        // 확인 페이지·빈 답은 빈 목록
        assertThat(YoutubeBroadcasts.streamsPage("<HTML><TITLE>302 Moved</TITLE></HTML>", now)).isEmpty();
        assertThat(YoutubeBroadcasts.streamsPage(null, now)).isEmpty();
    }

    @Test
    void readsStartFromWatchPage() {
        assertThat(YoutubeBroadcasts.startOf(Fixtures.text("youtube-watch-Ic8dDOPKdlE.html"))).isEqualTo(Instant.parse("2026-11-06T11:00:00Z"));
        // 끝난 방송은 실제 시작 시각이 남는다
        assertThat(YoutubeBroadcasts.startOf("{\"liveBroadcastDetails\":{\"isLiveNow\":false,\"startTimestamp\":\"2026-09-19T11:00:12+00:00\","
                + "\"endTimestamp\":\"2026-09-19T12:13:40+00:00\"}}")).isEqualTo(Instant.parse("2026-09-19T11:00:12Z"));
        // liveBroadcastDetails가 없으면 예약 화면의 시각
        assertThat(YoutubeBroadcasts.startOf("{\"scheduledStartTime\":\"1793962800\"}")).isEqualTo(Instant.parse("2026-11-06T11:00:00Z"));
    }

    @Test
    void unknownWithoutStart() {
        assertThat(YoutubeBroadcasts.startOf(null)).isNull();
        assertThat(YoutubeBroadcasts.startOf("<HTML><TITLE>302 Moved</TITLE></HTML>")).isNull();
        assertThat(YoutubeBroadcasts.startOf("{\"liveBroadcastDetails\":{\"isLiveNow\":false,\"startTimestamp\":\"2026-13-45T99:00:00+00:00\"}}")).isNull();
        // 일반 영상
        assertThat(YoutubeBroadcasts.startOf("{\"publishDate\":\"2026-10-28T19:25:00-07:00\"}")).isNull();
    }

    @Test
    void replacesOnlyChannelLinks() {
        assertThat(YoutubeBroadcasts.needsVideo(null)).isTrue();
        assertThat(YoutubeBroadcasts.needsVideo("https://www.youtube.com/@GenshinImpact_KR")).isTrue();
        assertThat(YoutubeBroadcasts.needsVideo("https://hoyo.link/ytTbjVVwf")).isFalse();
        assertThat(YoutubeBroadcasts.needsVideo("https://www.youtube.com/live/LHjOwvjrrVE")).isFalse();
        assertThat(YoutubeBroadcasts.needsVideo("https://www.twitch.tv/honkaistarrail")).isFalse();
        assertThat(new YoutubeBroadcasts.Candidate("Ic8dDOPKdlE", "3.8", "x", Instant.EPOCH).watchUrl())
                .isEqualTo("https://www.youtube.com/watch?v=Ic8dDOPKdlE");
    }
}
