package io.github.mb8019.warpluck.income;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class ZzzNoticeServiceTest {

    private static final String BASE = "https://hoyolab.test";
    private static final String LIST = BASE + "/community/post/wapi/getNewsList?gids=8&page_size=50&type=1";
    private static final HoyoIncomeProperties PROPERTIES = new HoyoIncomeProperties(true, true, BASE, 3, Duration.ofHours(6), Duration.ofMinutes(10),
            Duration.ofSeconds(1));
    private static final Instant NOW = Instant.parse("2026-12-15T02:00:00Z");

    private MockRestServiceServer server;
    private ZzzNoticeService service;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        service = new ZzzNoticeService(builder.build(), PROPERTIES, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static byte[] resource(String name) {
        try (InputStream in = ZzzNoticeServiceTest.class.getClassLoader().getResourceAsStream("income/" + name)) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private void expectPost(int id) {
        server.expect(requestTo(BASE + "/community/post/wapi/getPostFull?post_id=" + id))
                .andRespond(withSuccess(resource("zzz-post-" + id + ".json"), MediaType.APPLICATION_JSON));
    }

    @Test
    void readsThreeVersionsWithTheEndTheNoticeStatesEvenFromOldPostsWithoutHtml() {
        server.expect(requestTo(LIST)).andRespond(withSuccess(resource("zzz-list.json"), MediaType.APPLICATION_JSON));
        expectPost(47627486);
        // 지난 두 공지는 content가 "ko-kr"뿐이고 글은 structured_content에만 있다
        expectPost(47149468);
        expectPost(46622788);

        service.tick();

        KnownVersions known = service.versions();
        assertThat(known.stale()).isFalse();
        assertThat(known.versions()).extracting(GameVersion::label).containsExactly("3.4", "3.3", "3.2");
        assertThat(known.versions()).extracting(GameVersion::name).containsExactly("긴 나날의 끝자락", "다시 하늘을 향해", "그녀들의 숨겨진 과거");
        // 2026/12/02 07:00(KST) ~ "3.4 버전 종료 시각은 2027/01/13 07:00(KST)"
        assertThat(known.versions().get(0).startsAt()).isEqualTo(Instant.parse("2026-12-01T22:00:00Z"));
        assertThat(known.versions().get(0).endsAt()).isEqualTo(Instant.parse("2027-01-12T22:00:00Z"));
        assertThat(known.versions().get(0).estimatedEnd()).isFalse();
        assertThat(known.versions().get(1).startsAt()).isEqualTo(Instant.parse("2026-10-20T22:00:00Z"));
        assertThat(known.versions().get(1).endsAt()).isEqualTo(known.versions().get(0).startsAt());
        assertThat(known.versions().get(2).startsAt()).isEqualTo(Instant.parse("2026-09-08T22:00:00Z"));
        assertThat(known.versions()).allSatisfy(version -> assertThat(version.rewards()).containsExactly(
                new GameVersion.Reward("서버 점검 업데이트 보상", 300), new GameVersion.Reward("문제 수정 보상", 300)));
        server.verify();
    }

    @Test
    void changesNothingWhenANoticeCannotBeRead() {
        server.expect(requestTo(LIST)).andRespond(withSuccess(resource("zzz-list.json"), MediaType.APPLICATION_JSON));
        expectPost(47627486);
        server.expect(requestTo(BASE + "/community/post/wapi/getPostFull?post_id=47149468")).andRespond(withServerError());

        service.tick();

        assertThat(service.versions().versions()).isEmpty();
        server.verify();
    }

    @Test
    void keepsLiteralAngleBracketsInAPlainTextPostAndDropsAStatedEndThatMakesNoSense() {
        // 글자 그대로의 <…>가 꼬리표로 지워지면 "업데이트 시작 시간"이 사라진다. 적힌 끝(2030년)은 말이 안 돼서 버린다
        String body = "[업데이트 시작 시간]<참고>\n2026/12/02 07:00(KST)\n• 서버 점검 업데이트 보상\n보상 내용: 폴리크롬x300\n"
                + "3.4 버전 종료 시각은 2030/01/13 07:00(KST)입니다.\n" + "가".repeat(60);
        String delta = tools.jackson.databind.json.JsonMapper.shared().writeValueAsString(java.util.List.of(java.util.Map.of("insert", body)));
        String list = tools.jackson.databind.json.JsonMapper.shared().writeValueAsString(java.util.Map.of("retcode", 0, "data", java.util.Map.of("list",
                java.util.List.of(java.util.Map.of("post", java.util.Map.of("post_id", "1", "subject", "3.4 버전 「긴 나날의 끝자락」 업데이트 공지",
                        "created_at", 1796076000))))));
        String post = tools.jackson.databind.json.JsonMapper.shared().writeValueAsString(java.util.Map.of("retcode", 0, "data", java.util.Map.of("post",
                java.util.Map.of("post", java.util.Map.of("post_id", "1", "subject", "3.4 버전 「긴 나날의 끝자락」 업데이트 공지", "created_at", 1796076000,
                        "content", "ko-kr", "structured_content", delta)))));
        server.expect(requestTo(LIST)).andRespond(withSuccess(list, MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE + "/community/post/wapi/getPostFull?post_id=1")).andRespond(withSuccess(post, MediaType.APPLICATION_JSON));

        service.tick();

        KnownVersions known = service.versions();
        assertThat(known.versions()).extracting(GameVersion::label).containsExactly("3.4");
        assertThat(known.versions().get(0).startsAt()).isEqualTo(Instant.parse("2026-12-01T22:00:00Z"));
        assertThat(known.versions().get(0).endsAt()).isNull();
        assertThat(known.versions().get(0).rewards()).containsExactly(new GameVersion.Reward("서버 점검 업데이트 보상", 300));
    }
}
