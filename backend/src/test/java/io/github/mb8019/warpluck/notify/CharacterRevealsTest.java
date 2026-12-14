package io.github.mb8019.warpluck.notify;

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

/** 새 캐릭터 공개 글 고르기. 소식은 실제 HoYoLAB 한국어 "정보" 답에서 몇 편만 남긴 것이다 */
class CharacterRevealsTest {

    static JsonNode fixture(String name) {
        try {
            return JsonMapper.shared().readTree(Files.readString(Path.of("src/test/resources/reveal", name), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Test
    void starRailRevealsAreTheBracketedSeriesFollowedByAName() {
        List<CharacterReveals.Reveal> reveals = CharacterReveals.hoyolab("starrail", fixture("hoyolab-starrail.json"));
        // 「…」 제6화 | 철수(웹툰), 「기연 성혼」 출시 예정!(뽑기), 「폼폼 갤러리 | …」(이모티콘)는 고르지 않는다
        assertThat(reveals).extracting(CharacterReveals.Reveal::name, CharacterReveals.Reveal::id).containsExactly(
                tuple("아스트라 야오", "47228524"),
                tuple("에이언즈★아하", "46701189"),
                tuple("길가메시", "45152171"));
        CharacterReveals.Reveal first = reveals.getFirst();
        assertThat(first.title()).isEqualTo("「천외 위성 통신」 | 아스트라 야오");
        assertThat(first.url()).isEqualTo("https://www.hoyolab.com/article/47228524");
        assertThat(first.image()).startsWith("https://upload-os-bbs.hoyolab.com/upload/");
        assertThat(first.quote()).startsWith("「난 뉴에리두에서 온 가수, 아스트라 야오야.").endsWith("」");
        assertThat(first.postedAt()).isEqualTo(Instant.parse("2026-10-28T04:00:08Z"));
        assertThat(first.key()).isEqualTo("starrail:47228524");
        assertThat(first.nameKey()).isEqualTo("starrail:name:아스트라 야오");
    }

    @Test
    void zzzRevealsAreAgentFilesWithTheWideCover() {
        List<CharacterReveals.Reveal> reveals = CharacterReveals.hoyolab("zzz", fixture("hoyolab-zzz.json"));
        // [성우 공개] 로빈, 에이전트 메커니즘 소개 | 세베리안 편은 고르지 않는다
        assertThat(reveals).singleElement().satisfies(reveal -> {
            assertThat(reveal.name()).isEqualTo("로빈");
            // 프로필은 1440×5112로 아주 길어서 가로 표지(1200×675)를 쓴다
            assertThat(reveal.image()).contains("570305371e67f0ea6555b7fc295cb7c6");
            assertThat(reveal.quote()).startsWith("「무대를 두려워하지 말고, 느껴봐요.");
        });
    }

    @Test
    void genshinRevealsAreThreePicturePostsWithANameInTheBody() {
        List<CharacterReveals.Reveal> reveals = CharacterReveals.hoyolab("genshin", fixture("hoyolab-genshin.json"));
        // 캐릭터 트레일러(그림 한 장), "미탸 고문 관찰 기록"(그림 다섯 장)은 고르지 않는다.
        // 요약에 이름이 있으면 읽고, 요약이 잘린 글은 이름을 비워 둔다 (글 전체에서 찾는다)
        assertThat(reveals).extracting(CharacterReveals.Reveal::title, CharacterReveals.Reveal::name).containsExactly(
                tuple("격식 속에 감춘 칼날", null),
                tuple("여명을 밝히는 심판의 서리", "아나스타샤"));
        assertThat(reveals.getFirst().nameKey()).isNull();
        assertThat(CharacterReveals.genshinNameFromPost(fixture("hoyolab-post-47351623.json"))).isEqualTo("다니카");
        assertThat(reveals.getFirst().withName("다니카").nameKey()).isEqualTo("genshin:name:다니카");
    }

    @Test
    void titlesThatLookAlikeAreNotReveals() {
        assertThat(CharacterReveals.starRailName("「아하 타임」 | 펄")).isEqualTo("펄");
        assertThat(CharacterReveals.starRailName("「우주 유람 변주」 | 로빈•서머레토")).isEqualTo("로빈•서머레토");
        assertThat(CharacterReveals.starRailName("「천외 위성 통신」 토오사카 린")).isEqualTo("토오사카 린");
        assertThat(CharacterReveals.starRailName("「지략으로 miHoYo를 제압하는 웃음 신」 제6화 | 철수")).isEmpty();
        assertThat(CharacterReveals.starRailName("「기연 성혼」 출시 예정!")).isEmpty();
        assertThat(CharacterReveals.starRailName("「폼폼 갤러리 | 천성에 던진 승부수」")).isEmpty();
        assertThat(CharacterReveals.starRailName("「스타피스 페스티벌: 원 테이크」: 오디션과 출연을 통해 도전을 완료하면")).isEmpty();
        assertThat(CharacterReveals.starRailName("별무리 로또 | 「에이언즈★아하」 신규 코스튬")).isEmpty();
        assertThat(CharacterReveals.starRailName("〈붕괴: 스타레일〉 펄 캐릭터 PV——「희망을 그리는 방법」")).isEmpty();
        assertThat(CharacterReveals.zzzName("에이전트 파일 | 태양을 가져온 자 ")).isEqualTo("태양을 가져온 자");
        assertThat(CharacterReveals.zzzName("에이전트 미수록 영상 | 세베리안 편")).isEmpty();
        assertThat(CharacterReveals.genshinName("…——미탸 ◆ 이름: 발레리 ◆ 호칭: 천둥 요새")).isEqualTo("발레리");
        assertThat(CharacterReveals.genshinName("◆ 이름 : 다니카</strong></p><p>◆ 호칭: 여왕의 그림자")).isEqualTo("다니카");
        assertThat(CharacterReveals.genshinName("이름이 없는 글")).isNull();
    }

    @Test
    void wutheringWavesRevealsAreIntertwinedStarsVideos() {
        YoutubeFeed.Video lucille = new YoutubeFeed.Video("JX03F3W5QQs",
                "〈유니버스 인류 기록: 뒤얽힌 별들〉──루시엘 #명조 #명조워더링웨이브 #루시엘 #신연방 #명조연간대형스토리 #명조4ꓸ0",
                Instant.parse("2026-11-20T10:00:00Z"), true,
                "\"걱정 마, 이제부터는 나한테 맡겨!\"——루시엘\n\n아카이브▶ 버팔로 록의 고양이 귀 골드러너.");
        CharacterReveals.Reveal reveal = CharacterReveals.youtube(lucille);
        assertThat(reveal.game()).isEqualTo("wuwa");
        assertThat(reveal.name()).isEqualTo("루시엘");
        assertThat(reveal.title()).isEqualTo("〈유니버스 인류 기록: 뒤얽힌 별들〉──루시엘");
        assertThat(reveal.quote()).isEqualTo("\"걱정 마, 이제부터는 나한테 맡겨!\"——루시엘");
        assertThat(reveal.url()).isEqualTo("https://www.youtube.com/shorts/JX03F3W5QQs");
        assertThat(reveal.image()).isEqualTo("https://i.ytimg.com/vi/JX03F3W5QQs/hqdefault.jpg");
        assertThat(reveal.key()).isEqualTo("wuwa:JX03F3W5QQs");

        // 예전 모양 (공명자 화면 | 이름)
        assertThat(CharacterReveals.youtube(new YoutubeFeed.Video("aaaaaaaaaaa", "〈유니버스 인류 기록: 뒤얽힌 별들〉 공명자 화면 | 칸타렐라",
                Instant.parse("2025-03-25T10:00:00Z"), false, "")).name()).isEqualTo("칸타렐라");
        // 다른 영상은 고르지 않는다
        for (String title : new String[] {"썩은 뼈와 낡은 꿈 #신연방 #명조연간대형스토리 #명조4ꓸ0 #시뮤시스",
                "『명조:워더링 웨이브』 「릴리」 캐릭터 트레일러 | 공포를 잊으며", "공명자 모먼트 | 릴리 #명조 #명조워더링웨이브 #릴리",
                "〈유니버스 인류 기록: 수많은 창조물〉 - 바다의 선물"}) {
            assertThat(CharacterReveals.youtube(new YoutubeFeed.Video("bbbbbbbbbbb", title, Instant.parse("2026-11-18T10:00:00Z"), true, "")))
                    .as(title).isNull();
        }
    }

    @Test
    void silverPalaceCharacterTrailers() {
        // 공식 유튜브(@SilverPalace-Official)의 실제 제목들: 캐릭터 PV만 고른다
        CharacterReveals.Reveal reveal = CharacterReveals.silverPalace(new YoutubeFeed.Video("Pc28JZs8caY",
                "Silver Palace | Cinderella Character Trailer - A Fairy Tale Buried Beneath the Ashes", Instant.parse("2026-12-12T02:00:00Z"), false, ""));
        assertThat(reveal.game()).isEqualTo("silverpalace");
        assertThat(reveal.name()).isEqualTo("Cinderella");
        assertThat(reveal.quote()).isEqualTo("A Fairy Tale Buried Beneath the Ashes");
        assertThat(reveal.title()).isEqualTo("Silver Palace | Cinderella Character Trailer - A Fairy Tale Buried Beneath the Ashes");
        assertThat(reveal.url()).isEqualTo("https://www.youtube.com/watch?v=Pc28JZs8caY");
        assertThat(reveal.key()).isEqualTo("silverpalace:Pc28JZs8caY");
        assertThat(reveal.nameKey()).isEqualTo("silverpalace:name:Cinderella");
        // 이름이 두 낱말, 부제가 없는 제목, 해시태그
        assertThat(CharacterReveals.silverPalace(new YoutubeFeed.Video("ZcDBkBs7J6g", "Silver Palace | Cynthia II Character Trailer - To the Moonlit Court",
                Instant.parse("2026-11-10T02:00:00Z"), false, "")).name()).isEqualTo("Cynthia II");
        CharacterReveals.Reveal plain = CharacterReveals.silverPalace(new YoutubeFeed.Video("aaaaaaaaaaa", "Silver Palace | Rex Character Trailer #SilverPalace",
                Instant.parse("2026-11-10T02:00:00Z"), false, ""));
        assertThat(plain.name()).isEqualTo("Rex");
        assertThat(plain.quote()).isEmpty();
        assertThat(plain.title()).isEqualTo("Silver Palace | Rex Character Trailer");
        // 다른 영상과 쇼츠는 고르지 않는다
        for (String title : new String[] {"Silver Palace | Cinderella Character Demo - The Vengeful Ant", "Silver Palace | Official Launch Special Preview",
                "Silver Palace | Version 1.0 Trailer - Burned to Cinders", "Ashley: Night of Enchantment Demo", "Hidden Pages | The Burning Stone Mystery",
                "Silver Palace | Official Launch Trailer - The Hour of Unveiling", "Silver Palace | Lore Trailer - The Opening of a Fairy Tale",
                "Silver Palace | Character Trailer", "Silver Palace | New Character Trailer - Cinderella", "Silver Palace | Official Character Trailer"}) {
            assertThat(CharacterReveals.silverPalace(new YoutubeFeed.Video("bbbbbbbbbbb", title, Instant.parse("2026-12-12T03:00:00Z"), false, "")))
                    .as(title).isNull();
        }
        assertThat(CharacterReveals.silverPalace(new YoutubeFeed.Video("ccccccccccc", "Silver Palace | Cinderella Character Trailer - Short",
                Instant.parse("2026-12-12T03:00:00Z"), true, ""))).isNull();
        assertThat(CharacterReveals.silverPalace(null)).isNull();
        // 전각 막대·줄표, 괄호나 따옴표로 이어지는 부제도 받는다
        for (String title : new String[] {"Silver Palace｜Gratia Character Trailer｜The Quiet Verdict", "Silver Palace | Gratia Character Trailer － The Quiet Verdict",
                "Silver Palace | Gratia Character Trailer (JP Dub)", "Silver Palace | Gratia Character Trailer \"The Quiet Verdict\""}) {
            CharacterReveals.Reveal other = CharacterReveals.silverPalace(new YoutubeFeed.Video("ddddddddddd", title, Instant.parse("2026-12-12T03:00:00Z"), false, ""));
            assertThat(other).as(title).isNotNull();
            assertThat(other.name()).as(title).isEqualTo("Gratia");
        }
        assertThat(CharacterReveals.silverPalace(new YoutubeFeed.Video("ddddddddddd", "Silver Palace｜Gratia Character Trailer｜The Quiet Verdict",
                Instant.parse("2026-12-12T03:00:00Z"), false, "")).quote()).isEqualTo("The Quiet Verdict");
        // 이름이 길어도 기억하는 열쇠는 DB 칸(40자)을 넘지 않는다
        CharacterReveals.Reveal longName = CharacterReveals.silverPalace(new YoutubeFeed.Video("eeeeeeeeeee",
                "Silver Palace | Cinderella & Cynthia II Character Trailer - Duet", Instant.parse("2026-12-12T03:00:00Z"), false, ""));
        assertThat(longName.name()).isEqualTo("Cinderella & Cynthia II");
        assertThat(longName.nameKey()).hasSize(40).isEqualTo("silverpalace:name:Cinderella & Cynthia I");
    }

    @Test
    void oddAnswersGiveNothing() {
        assertThat(CharacterReveals.hoyolab("starrail", null)).isNull();
        assertThat(CharacterReveals.hoyolab("starrail", JsonMapper.shared().readTree("{\"retcode\":-1,\"data\":null}"))).isNull();
        assertThat(CharacterReveals.hoyolab("starrail", JsonMapper.shared().readTree("{\"retcode\":0,\"data\":{\"list\":[]}}"))).isEmpty();
        // 그림이 없거나 HoYoLAB 그림이 아니면 고르지 않는다
        assertThat(CharacterReveals.hoyolab("zzz", JsonMapper.shared().readTree("""
                {"retcode":0,"data":{"list":[
                 {"post":{"post_id":"1","subject":"에이전트 파일 | 가","desc":"","created_at":1790000000},"image_list":[],"cover_list":[]},
                 {"post":{"post_id":"2","subject":"에이전트 파일 | 나","desc":"","created_at":1790000000},
                  "image_list":[{"url":"https://evil.example.com/a.png","width":100,"height":100}],"cover_list":[]}]}}
                """))).isEmpty();
        assertThat(CharacterReveals.genshinNameFromPost(null)).isNull();
    }
}
