package io.github.mb8019.warpluck.limbus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

class SteamNewsTest {

    @Test
    void readsPostsNewestFirstAndDropsBrokenOnes() {
        String json = """
                {"appnews":{"appid":1973530,"newsitems":[
                  {"gid":"1836506165575421","title":"New Event - The 9th Walpurgis Night","date":1783328372,
                   "contents":"[img]{STEAM_CLAN_IMAGE}/43587230/5faf585e033d5242c054fb8a934c6a97c03d5f01.png[/img]"},
                  {"gid":"1847286114044226","title":"  2026.10.29 (KST)   New Identity Preview ","date":1793006952,"contents":""},
                  {"gid":"not-a-number","title":"broken id","date":1793006952},
                  {"gid":"1","title":"","date":1793006952},
                  {"gid":"2","title":"no date"},
                  {"gid":"3","title":"%s","date":1793006952}
                ]}}""".formatted("T".repeat(300));

        List<SteamNews.Post> posts = SteamNews.parse(JsonMapper.shared().readTree(json));

        assertThat(posts).extracting(SteamNews.Post::gid).containsExactly("1847286114044226", "3", "1836506165575421");
        assertThat(posts.getFirst().title()).isEqualTo("2026.10.29 (KST) New Identity Preview");
        assertThat(posts.getFirst().postedAt()).isEqualTo(Instant.ofEpochSecond(1793006952));
        assertThat(posts.get(1).title()).hasSize(SteamNews.MAX_TITLE + 1).endsWith("…");
        assertThatThrownBy(() -> SteamNews.parse(JsonMapper.shared().readTree("{\"error\":1}"))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void sortsTitlesIntoKinds() {
        assertThat(SteamNews.kind("2026.07.09 (KST) The 9th Walpurgis Night New Identities & E.G.O Preview")).isEqualTo("walpurgis");
        assertThat(SteamNews.kind("The 9th Walpurgis Night - PV")).isEqualTo("walpurgis");
        assertThat(SteamNews.kind("2026.10.29 (KST) New Identity Preview")).isEqualTo("extraction");
        assertThat(SteamNews.kind("2026.09.03 (KST) New E.G.O Target Extraction")).isEqualTo("extraction");
        assertThat(SteamNews.kind("Notice: Ver. 1.117.0 Known Issues and Hotfix ETA")).isEqualTo("fix");
        assertThat(SteamNews.kind("2026, Oct. 29th Scheduled Update Notice")).isEqualTo("update");
        assertThat(SteamNews.kind("(Steam) Notice: Ver. 1.116.1 Update")).isEqualTo("update");
        assertThat(SteamNews.kind("[Limbus Company] Chapter10 PV")).isEqualTo("video");
        assertThat(SteamNews.kind("[Limbus Company] Chapter10 Teaser")).isEqualTo("video");
        assertThat(SteamNews.kind("New Content - Mirror of Sisyphe")).isEqualTo("event");
        assertThat(SteamNews.kind("Guide on Season 8: Punctum")).isEqualTo("notice");
    }

    @Test
    void readsDatesFromTitles() {
        assertThat(SteamNews.titleDate("2026.10.29 (KST) New Identity Preview")).isEqualTo(LocalDate.of(2026, 10, 29));
        assertThat(SteamNews.titleDate("2026, Oct. 29th Scheduled Update Notice")).isEqualTo(LocalDate.of(2026, 10, 29));
        assertThat(SteamNews.titleDate("2026, Sep. 3rd Scheduled Update Notice")).isEqualTo(LocalDate.of(2026, 9, 3));
        assertThat(SteamNews.titleDate("2026, Aug. 1st Scheduled Update Notice")).isEqualTo(LocalDate.of(2026, 8, 1));
        assertThat(SteamNews.titleDate("Preliminary Notice: New Content and Event for 2026.08.20 (KST)")).isEqualTo(LocalDate.of(2026, 8, 20));
        assertThat(SteamNews.titleDate("2026.02.30 (KST) New Identity Preview")).isNull();
        assertThat(SteamNews.titleDate("2026, Foo. 3rd Scheduled Update")).isNull();
        assertThat(SteamNews.titleDate("New Content - Mirror of Sisyphe")).isNull();
    }

    @Test
    void findsTheWalpurgisNumberImagesAndVideos() {
        assertThat(SteamNews.walpurgisNumber("New Event - The 9th Walpurgis Night")).isEqualTo(9);
        assertThat(SteamNews.walpurgisNumber("The 11th walpurgis night - PV")).isEqualTo(11);
        assertThat(SteamNews.walpurgisNumber("2027.01.08 (KST) 제10회 발푸르기스의 밤 신규 인격")).isEqualTo(10);
        assertThat(SteamNews.walpurgisNumber("Mirror of Sisyphe")).isNull();
        assertThat(SteamNews.walpurgisNumber(null)).isNull();

        String contents = "text [img]{STEAM_CLAN_IMAGE}/43587230/5faf585e033d5242c054fb8a934c6a97c03d5f01.png[/img]"
                + "[img]{STEAM_CLAN_IMAGE}/43587230/e56ba009b1662a2d9b519fa445ec93ac732af5ee.png[/img]";
        assertThat(SteamNews.firstImage(contents, "https://clan.akamai.steamstatic.com/images/"))
                .isEqualTo("https://clan.akamai.steamstatic.com/images/43587230/5faf585e033d5242c054fb8a934c6a97c03d5f01.png");
        assertThat(SteamNews.firstImage(contents, "https://clan.akamai.steamstatic.com/images"))
                .isEqualTo("https://clan.akamai.steamstatic.com/images/43587230/5faf585e033d5242c054fb8a934c6a97c03d5f01.png");
        // 다른 곳의 이미지나 이상한 경로는 쓰지 않는다
        assertThat(SteamNews.firstImage("[img]https://evil.test/x.png[/img]", "https://clan.akamai.steamstatic.com/images/")).isNull();
        assertThat(SteamNews.firstImage("[img]{STEAM_CLAN_IMAGE}/../../x.png[/img]", "https://clan.akamai.steamstatic.com/images/")).isNull();
        assertThat(SteamNews.firstImage(contents, "javascript:alert(1)")).isNull();

        assertThat(SteamNews.youtubeId("[previewyoutube=cOiTxnqcNyE;full][/previewyoutube]")).isEqualTo("cOiTxnqcNyE");
        assertThat(SteamNews.youtubeId("[previewyoutube=bad][/previewyoutube]")).isNull();
        assertThat(SteamNews.url(1973530, "1836506165575421")).isEqualTo("https://store.steampowered.com/news/app/1973530/view/1836506165575421");
    }

    @Test
    void readsImagesFromBothSteamEditors() {
        String base = "https://clan.akamai.steamstatic.com/images/";
        assertThat(SteamNews.firstImage("[p][img src=\"{STEAM_CLAN_IMAGE}/39827373/e0710df7ce94494a0f6f716e3841d10e5e9da8e5.png\"][/img][/p]", base))
                .isEqualTo(base + "39827373/e0710df7ce94494a0f6f716e3841d10e5e9da8e5.png");
        assertThat(SteamNews.firstImage("[img]{STEAM_CLAN_IMAGE}/43587230/5faf585e033d5242c054fb8a934c6a97c03d5f01.png[/img]", base))
                .isEqualTo(base + "43587230/5faf585e033d5242c054fb8a934c6a97c03d5f01.png");
        // 스팀 이미지 서버가 아닌 그림은 쓰지 않는다
        assertThat(SteamNews.firstImage("[img src=\"https://evil.test/a.png\"][/img]", base)).isNull();
    }

    @Test
    void summarisesTheBodyWithoutMarkup() {
        String contents = "[p][img src=\"{STEAM_CLAN_IMAGE}/1/0123456789abcdef0123.png\"][/img][/p][p]Thank you to [i]all[/i] players!"
                + "　[url=https://example.test]Read more[/url] https://example.test/x[/p][list][*]One[*]Two[/list]";
        assertThat(SteamNews.summary(contents, 200)).isEqualTo("Thank you to all players! Read more One Two");
        assertThat(SteamNews.summary("[p]" + "word ".repeat(100) + "[/p]", 30)).isEqualTo("word word word word word word…");
        assertThat(SteamNews.summary("[p][/p][img src=\"x\"][/img]", 50)).isNull();
        assertThat(SteamNews.summary(null, 50)).isNull();
        assertThat(SteamNews.summary("", 50)).isNull();
    }
}
