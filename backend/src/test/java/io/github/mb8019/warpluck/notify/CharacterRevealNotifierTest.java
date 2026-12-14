package io.github.mb8019.warpluck.notify;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withNoContent;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(OutputCaptureExtension.class)
class CharacterRevealNotifierTest {

    private static final String WEBHOOK = "https://discord.test/api/webhooks/123/SECRET-TOKEN-xyz";
    private static final String HOYOLAB = "https://hoyolab.test";
    private static final String WUWA = "UCKuq0c-RXYaulECSuu5hFug";
    private static final String SILVER_PALACE = "UC53zdVfeiX0CSqm-pwol-3A";
    private static final String ROLES = "genshin=111111111111111111,starrail=222222222222222222,wuwa=<@&444444444444444444>,silverpalace=888888888888888888";
    /** 한국 시간 2026년 11월 7일 오후 3시: 원신 7.3 캐릭터 공개(11/6 아나스타샤, 11/7 다니카) 직후 */
    private static final Instant NOW = Instant.parse("2026-11-07T06:00:00Z");
    private static final YoutubeFeed.Video LUCILLE = new YoutubeFeed.Video("JX03F3W5QQs",
            "〈유니버스 인류 기록: 뒤얽힌 별들〉──루시엘 #명조 #명조워더링웨이브 #루시엘", Instant.parse("2026-11-07T03:00:00Z"), true,
            "\"걱정 마, 이제부터는 나한테 맡겨!\"——루시엘\n아카이브▶ 버팔로 록의 고양이 귀 골드러너.");
    private static final YoutubeFeed.Video OTHER = new YoutubeFeed.Video("I4GrsH-S-zA", "썩은 뼈와 낡은 꿈 #신연방 #명조4ꓸ0",
            Instant.parse("2026-11-07T02:00:00Z"), true, "썩은 뼈와 낡은 꿈");

    private final List<String> bodies = new ArrayList<>();
    private final YoutubeFeed feed = mock(YoutubeFeed.class);
    /** 실버 팰리스 채널 (정해 둔 테스트에서만 본다: 다른 테스트는 예전 설정처럼 비워 둔다) */
    private String silverPalaceChannel;
    private NotifiedNews notified;
    private JdbcClient jdbc;
    private MockRestServiceServer hoyolab;
    private MockRestServiceServer discord;
    private RestClient hoyolabClient;
    private RestClient discordClient;

    @BeforeEach
    void setUp() throws IOException {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                "jdbc:h2:mem:reveals-" + UUID.randomUUID() + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "");
        jdbc = JdbcClient.create(dataSource);
        // 실제 마이그레이션 SQL로 표를 만든다
        jdbc.sql(Files.readString(Path.of("src/main/resources/db/migration/V9__notified_news.sql"), StandardCharsets.UTF_8)).update();
        notified = new NotifiedNews(jdbc);
        RestClient.Builder hoyolabBuilder = RestClient.builder();
        hoyolab = MockRestServiceServer.bindTo(hoyolabBuilder).ignoreExpectOrder(true).build();
        hoyolabClient = hoyolabBuilder.build();
        RestClient.Builder discordBuilder = RestClient.builder();
        discord = MockRestServiceServer.bindTo(discordBuilder).build();
        discordClient = discordBuilder.build();
        when(feed.videos(WUWA)).thenReturn(Optional.of(List.of(LUCILLE, OTHER)));
    }

    private CharacterRevealNotifier notifier(Instant now) {
        return notifier(WEBHOOK, ROLES, true, now);
    }

    private CharacterRevealNotifier notifier(String webhook, String roles, boolean enabled, Instant now) {
        CodeNotifyProperties notify = new CodeNotifyProperties(webhook, roles, null, "0 0 9-23 * * *", "Asia/Seoul", Duration.ofSeconds(1), null);
        CharacterRevealProperties properties = new CharacterRevealProperties(enabled, HOYOLAB, WUWA, silverPalaceChannel, "0 3/10 9-23 * * *",
                Duration.ofDays(2), Duration.ofSeconds(1));
        return new CharacterRevealNotifier(hoyolabClient, feed, notified, discordClient, notify, properties, Clock.fixed(now, ZoneOffset.UTC),
                Duration.ZERO);
    }

    private static String fixture(String name) {
        try {
            return Files.readString(Path.of("src/test/resources/reveal", name), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private void expectLists() {
        for (String[] game : new String[][] {{"2", "genshin"}, {"6", "starrail"}, {"8", "zzz"}}) {
            hoyolab.expect(requestTo(HOYOLAB + "/community/post/wapi/getNewsList?gids=" + game[0] + "&page_size=20&type=3"))
                    .andExpect(header("x-rpc-language", "ko-kr"))
                    .andRespond(withSuccess(fixture("hoyolab-" + game[1] + ".json"), MediaType.APPLICATION_JSON));
        }
    }

    private void expectFullPost() {
        hoyolab.expect(requestTo(HOYOLAB + "/community/post/wapi/getPostFull?post_id=47351623&read=1"))
                .andExpect(header("x-rpc-language", "ko-kr"))
                .andRespond(withSuccess(fixture("hoyolab-post-47351623.json"), MediaType.APPLICATION_JSON));
    }

    private void expectPosts(int count) {
        discord.expect(ExpectedCount.times(count), requestTo(WEBHOOK))
                .andExpect(method(HttpMethod.POST))
                .andExpect(request -> bodies.add(((MockClientHttpRequest) request).getBodyAsString()))
                .andRespond(withNoContent());
    }

    private JsonNode body(int index) {
        return JsonMapper.shared().readTree(bodies.get(index));
    }

    private List<String> remembered() {
        return jdbc.sql("select item_id from notified_news where source = 'character-reveal' order by item_id").query(String.class).list();
    }

    @Test
    void announcesRecentRevealsOnceAndOnlyRemembersOlderOnes(CapturedOutput output) {
        expectLists();
        expectFullPost();
        expectPosts(3);
        assertThat(notifier(NOW).check()).isEqualTo(3);
        hoyolab.verify();
        discord.verify();

        // 올라온 차례로: 아나스타샤(11/6) → 루시엘(11/7 12시) → 다니카(11/7 1시)
        JsonNode anastasia = body(0);
        assertThat(anastasia.path("username").asString()).isEqualTo("워프럭");
        assertThat(anastasia.path("content").asString()).isEqualTo("<@&111111111111111111> 원신 새 캐릭터 아나스타샤가 공개됐어요");
        JsonNode embed = anastasia.path("embeds").get(0);
        assertThat(embed.path("title").asString()).isEqualTo("여명을 밝히는 심판의 서리");
        assertThat(embed.path("url").asString()).isEqualTo("https://www.hoyolab.com/article/47339559");
        assertThat(embed.path("color").asInt()).isEqualTo(0xf1c96b);
        assertThat(embed.path("image").path("url").asString()).startsWith("https://upload-os-bbs.hoyolab.com/upload/");
        assertThat(embed.path("description").asString()).startsWith("「…아직도 난 그때를 잊지 못한다.");
        assertThat(embed.path("footer").path("text").asString()).isEqualTo("HoYoLAB 공식 소식");
        assertThat(anastasia.path("allowed_mentions").path("roles")).singleElement()
                .satisfies(role -> assertThat(role.asString()).isEqualTo("111111111111111111"));
        assertThat(anastasia.path("allowed_mentions").path("parse").isEmpty()).isTrue();

        JsonNode lucille = body(1);
        assertThat(lucille.path("content").asString()).isEqualTo("<@&444444444444444444> 명조 새 캐릭터 루시엘이 공개됐어요");
        assertThat(lucille.path("embeds").get(0).path("url").asString()).isEqualTo("https://www.youtube.com/shorts/JX03F3W5QQs");
        assertThat(lucille.path("embeds").get(0).path("image").path("url").asString()).isEqualTo("https://i.ytimg.com/vi/JX03F3W5QQs/hqdefault.jpg");
        assertThat(lucille.path("embeds").get(0).path("footer").path("text").asString()).isEqualTo("명조 한국 공식 유튜브");
        // 따옴표는 그대로, 디스코드 서식 글자만 막는다
        assertThat(lucille.path("embeds").get(0).path("description").asString()).isEqualTo("\"걱정 마, 이제부터는 나한테 맡겨!\"——루시엘");

        // 요약이 잘린 글은 글 전체에서 이름을 찾아 넣는다
        assertThat(body(2).path("content").asString()).isEqualTo("<@&111111111111111111> 원신 새 캐릭터 다니카가 공개됐어요");
        assertThat(body(2).path("embeds").get(0).path("title").asString()).isEqualTo("격식 속에 감춘 칼날");

        // 2일이 지난 스타레일·젠레스 공개는 보내지 않고 기억만 한다
        assertThat(remembered()).contains("starrail:47228524", "starrail:46701189", "starrail:45152171", "zzz:47185723",
                "genshin:47339559", "genshin:name:아나스타샤", "genshin:47351623", "genshin:name:다니카", "wuwa:JX03F3W5QQs", "wuwa:name:루시엘");
        assertThat(output.getAll()).contains("discord character reveal notification sent: genshin:47351623").doesNotContain("SECRET-TOKEN");

        // 다음 확인: 보낼 것이 없다 (글 전체도 다시 받지 않는다)
        hoyolab.reset();
        discord.reset();
        expectLists();
        assertThat(notifier(NOW.plus(Duration.ofMinutes(10))).check()).isZero();
        hoyolab.verify();
        discord.verify();
    }

    @Test
    void silverPalaceCharacterTrailersAreAnnouncedOnce() {
        silverPalaceChannel = SILVER_PALACE;
        // 한국 시간 12월 12일 오후 3시: 신데렐라 캐릭터 PV(오전 11시)와 뒤따른 캐릭터 데모(낮 12시)
        Instant now = Instant.parse("2026-12-12T06:00:00Z");
        when(feed.videos(WUWA)).thenReturn(Optional.of(List.of()));
        when(feed.videos(SILVER_PALACE)).thenReturn(Optional.of(List.of(
                new YoutubeFeed.Video("Is9TcB-yKTA", "Silver Palace | Cinderella Character Demo - The Vengeful Ant", Instant.parse("2026-12-12T03:00:00Z"), false, ""),
                new YoutubeFeed.Video("Pc28JZs8caY", "Silver Palace | Cinderella Character Trailer - A Fairy Tale Buried Beneath the Ashes",
                        Instant.parse("2026-12-12T02:00:00Z"), false, "Watch now"),
                new YoutubeFeed.Video("ZcDBkBs7J6g", "Silver Palace | Cynthia II Character Trailer - To the Moonlit Court",
                        Instant.parse("2026-11-10T02:00:00Z"), false, ""))));
        expectLists();
        expectPosts(1);
        assertThat(notifier(now).check()).isEqualTo(1);
        discord.verify();

        JsonNode sent = body(0);
        assertThat(sent.path("content").asString()).isEqualTo("<@&888888888888888888> 실버 팰리스 캐릭터 PV가 올라왔어요 (Cinderella)");
        JsonNode embed = sent.path("embeds").get(0);
        assertThat(embed.path("title").asString()).isEqualTo("Silver Palace | Cinderella Character Trailer - A Fairy Tale Buried Beneath the Ashes");
        assertThat(embed.path("url").asString()).isEqualTo("https://www.youtube.com/watch?v=Pc28JZs8caY");
        assertThat(embed.path("color").asInt()).isEqualTo(0xc9d2e8);
        assertThat(embed.path("description").asString()).isEqualTo("A Fairy Tale Buried Beneath the Ashes");
        assertThat(embed.path("image").path("url").asString()).isEqualTo("https://i.ytimg.com/vi/Pc28JZs8caY/hqdefault.jpg");
        assertThat(embed.path("footer").path("text").asString()).isEqualTo("실버 팰리스 공식 유튜브");
        assertThat(sent.path("allowed_mentions").path("roles")).singleElement()
                .satisfies(role -> assertThat(role.asString()).isEqualTo("888888888888888888"));
        // 한 달 전 PV는 기억만 하고, 캐릭터 데모는 보지 않는다
        assertThat(remembered()).contains("silverpalace:Pc28JZs8caY", "silverpalace:name:Cinderella", "silverpalace:ZcDBkBs7J6g")
                .doesNotContain("silverpalace:Is9TcB-yKTA");

        // 다음 확인에는 다시 보내지 않는다
        hoyolab.reset();
        discord.reset();
        expectLists();
        assertThat(notifier(now.plus(Duration.ofMinutes(10))).check()).isZero();
        discord.verify();
    }

    @Test
    void silverPalaceFeedDownDoesNotStopTheOthers(CapturedOutput output) {
        silverPalaceChannel = SILVER_PALACE;
        when(feed.videos(SILVER_PALACE)).thenReturn(Optional.empty());
        expectLists();
        expectFullPost();
        expectPosts(3);
        assertThat(notifier(NOW).check()).isEqualTo(3);
        discord.verify();
        assertThat(output.getAll()).contains("character reveals for silverpalace unavailable");
    }

    @Test
    void theSameCharacterIsCalledOnceEvenIfPostedTwice() {
        // 같은 공개를 쇼츠와 일반 영상으로 같이 올린 경우
        YoutubeFeed.Video again = new YoutubeFeed.Video("ZZ03F3W5QQs", LUCILLE.title(), LUCILLE.published().plusSeconds(60), false,
                LUCILLE.description());
        when(feed.videos(WUWA)).thenReturn(Optional.of(List.of(LUCILLE, again)));
        expectLists();
        expectFullPost();
        expectPosts(3);
        assertThat(notifier(NOW).check()).isEqualTo(3);
        discord.verify();
        assertThat(bodies).filteredOn(raw -> raw.contains("루시엘")).hasSize(1);
        assertThat(remembered()).contains("wuwa:ZZ03F3W5QQs");
    }

    @Test
    void waitsForMorningAndDoesNotEvenAsk() {
        // 한국 시간 새벽 3시
        assertThat(notifier(Instant.parse("2026-11-06T18:00:00Z")).check()).isZero();
        hoyolab.verify();
        discord.verify();
        verify(feed, never()).videos(any());
        assertThat(remembered()).isEmpty();
    }

    @Test
    void triesAgainWhenDiscordDoesNotTakeIt() {
        expectLists();
        discord.expect(requestTo(WEBHOOK)).andRespond(withServerError());
        assertThat(notifier(NOW).check()).isZero();
        discord.verify();
        // 오래된 글만 기억했고, 보내지 못한 공개는 기억하지 않았다
        assertThat(remembered()).doesNotContain("genshin:47339559", "wuwa:JX03F3W5QQs");

        hoyolab.reset();
        discord.reset();
        expectLists();
        expectFullPost();
        expectPosts(3);
        assertThat(notifier(NOW.plus(Duration.ofMinutes(10))).check()).isEqualTo(3);
        discord.verify();
    }

    @Test
    void aGameThatCannotBeReachedDoesNotStopTheOthers(CapturedOutput output) {
        hoyolab.expect(requestTo(HOYOLAB + "/community/post/wapi/getNewsList?gids=2&page_size=20&type=3")).andRespond(withServerError());
        for (String[] game : new String[][] {{"6", "starrail"}, {"8", "zzz"}}) {
            hoyolab.expect(requestTo(HOYOLAB + "/community/post/wapi/getNewsList?gids=" + game[0] + "&page_size=20&type=3"))
                    .andRespond(withSuccess(fixture("hoyolab-" + game[1] + ".json"), MediaType.APPLICATION_JSON));
        }
        when(feed.videos(WUWA)).thenReturn(Optional.empty());
        assertThat(notifier(NOW).check()).isZero();
        assertThat(output.getAll()).contains("character reveals for genshin unavailable").contains("character reveals for wuwa unavailable");
        // 받은 게임(스타레일·젠레스)의 지난 공개는 기억했다
        assertThat(remembered()).contains("starrail:47228524", "zzz:47185723").noneMatch(key -> key.startsWith("genshin"));
    }

    @Test
    void withoutRolesItStillPostsButMentionsNobody() {
        expectLists();
        expectFullPost();
        expectPosts(3);
        assertThat(notifier(WEBHOOK, null, true, NOW).check()).isEqualTo(3);
        assertThat(body(0).path("content").asString()).isEqualTo("원신 새 캐릭터 아나스타샤가 공개됐어요");
        assertThat(body(0).path("allowed_mentions").has("roles")).isFalse();
    }

    @Test
    void schedulesOnlyWhenOnWithAValidTime() {
        ScheduledTaskRegistrar on = new ScheduledTaskRegistrar();
        notifier(NOW).configureTasks(on);
        assertThat(on.getCronTaskList()).singleElement().satisfies(task -> assertThat(task.getExpression()).isEqualTo("0 3/10 9-23 * * *"));

        for (CharacterRevealNotifier off : new CharacterRevealNotifier[] {notifier("", ROLES, true, NOW), notifier(WEBHOOK, ROLES, false, NOW)}) {
            ScheduledTaskRegistrar registrar = new ScheduledTaskRegistrar();
            off.configureTasks(registrar);
            assertThat(registrar.getCronTaskList()).isEmpty();
            assertThat(off.check()).isZero();
        }
        hoyolab.verify();
        discord.verify();

        CodeNotifyProperties notify = new CodeNotifyProperties(WEBHOOK, null, null, "0 0 9-23 * * *", "Asia/Seoul", Duration.ofSeconds(1), null);
        CharacterRevealNotifier wrong = new CharacterRevealNotifier(hoyolabClient, feed, notified, discordClient, notify,
                new CharacterRevealProperties(true, HOYOLAB, WUWA, null, "10분마다", null, null), Clock.fixed(NOW, ZoneOffset.UTC), Duration.ZERO);
        assertThat(wrong.cron()).isEqualTo(CharacterRevealNotifier.DEFAULT_CRON);
    }
}
