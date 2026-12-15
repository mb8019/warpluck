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
import java.time.ZoneId;
import java.time.ZoneOffset;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class WuwaNoticeServiceTest {

    private static final String BASE = "https://kuro.test/kr";
    private static final WuwaIncomeProperties PROPERTIES = new WuwaIncomeProperties(true, BASE + "/", 3, Duration.ofHours(6), Duration.ofMinutes(10),
            Duration.ofSeconds(1));

    private MockRestServiceServer server;
    private WuwaNoticeService service;
    private Instant now = Instant.parse("2026-12-14T08:00:00Z");

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        Clock clock = new Clock() {
            @Override
            public ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return now;
            }
        };
        service = new WuwaNoticeService(builder.build(), PROPERTIES, clock);
    }

    private static byte[] resource(String name) {
        try (InputStream in = WuwaNoticeServiceTest.class.getClassLoader().getResourceAsStream("income/" + name)) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private void expectMenu() {
        server.expect(requestTo(BASE + "/ArticleMenu.json")).andRespond(withSuccess(resource("wuwa-menu.json"), MediaType.APPLICATION_JSON));
    }

    private void expectArticle(int id) {
        server.expect(requestTo(BASE + "/article/" + id + ".json"))
                .andRespond(withSuccess(resource("wuwa-article-" + id + ".json"), MediaType.APPLICATION_JSON));
    }

    @Test
    void readsTheNewestThreeVersionsAndJoinsThem() {
        expectMenu();
        expectArticle(5784);
        expectArticle(5572);
        expectArticle(5358);

        service.tick();

        WuwaNoticeService.Known known = service.versions();
        assertThat(known.checkedAt()).isEqualTo(now);
        assertThat(known.stale()).isFalse();
        assertThat(known.versions()).extracting(GameVersion::label).containsExactly("3.8", "3.7", "3.6");
        // 지난 버전은 다음 버전 점검이 시작할 때 끝난다 (어림이 아니다)
        assertThat(known.versions().get(1).endsAt()).isEqualTo(known.versions().get(0).startsAt());
        assertThat(known.versions().get(1).estimatedEnd()).isFalse();
        assertThat(known.versions().get(2).endsAt()).isEqualTo(known.versions().get(1).startsAt());
        assertThat(known.versions().get(0).endsAt()).isEqualTo(Instant.parse("2026-12-21T20:00:00Z"));
        assertThat(known.versions().get(0).estimatedEnd()).isFalse();
        server.verify();
    }

    @Test
    void doesNotAskAgainUntilItIsTime() {
        expectMenu();
        expectArticle(5784);
        expectArticle(5572);
        expectArticle(5358);
        service.tick();
        now = now.plus(Duration.ofHours(5));

        service.tick();

        server.verify();
    }

    @Test
    void rereadsOnlyTheNewestNoticeLater() {
        expectMenu();
        expectArticle(5784);
        expectArticle(5572);
        expectArticle(5358);
        service.tick();
        now = now.plus(Duration.ofHours(7));
        server.reset();
        expectMenu();
        expectArticle(5784);

        service.tick();

        assertThat(service.versions().checkedAt()).isEqualTo(now);
        assertThat(service.versions().versions()).hasSize(3);
        server.verify();
    }

    @Test
    void keepsWhatItHadWhenTheListFails() {
        expectMenu();
        expectArticle(5784);
        expectArticle(5572);
        expectArticle(5358);
        service.tick();
        Instant first = now;
        now = now.plus(Duration.ofHours(7));
        server.reset();
        server.expect(requestTo(BASE + "/ArticleMenu.json")).andRespond(withServerError());

        service.tick();

        assertThat(service.versions().versions()).hasSize(3);
        assertThat(service.versions().checkedAt()).isEqualTo(first);
        assertThat(service.versions().stale()).isTrue();
        // 못 받았으면 받는 간격을 기다리지 않고 다음 확인 때 다시 해 본다
        now = now.plus(Duration.ofMinutes(10));
        server.verify();
        server.reset();
        expectMenu();
        expectArticle(5784);
        service.tick();
        assertThat(service.versions().stale()).isFalse();
        server.verify();
    }

    @Test
    void changesNothingWhenANoticeIsMissing() {
        expectMenu();
        expectArticle(5784);
        server.expect(requestTo(BASE + "/article/5572.json")).andRespond(withServerError());

        service.tick();

        assertThat(service.versions().versions()).isEmpty();
        assertThat(service.versions().checkedAt()).isNull();
        assertThat(service.versions().stale()).isFalse();
        server.verify();
    }

    @Test
    void survivesAnOddList() {
        server.expect(requestTo(BASE + "/ArticleMenu.json")).andRespond(withSuccess("{\"not\":\"a list\"}", MediaType.APPLICATION_JSON));
        service.tick();
        assertThat(service.versions().versions()).isEmpty();

        now = now.plus(Duration.ofMinutes(10));
        server.reset();
        server.expect(requestTo(BASE + "/ArticleMenu.json"))
                .andRespond(withSuccess("[1,null,\"x\",{\"articleId\":\"../x\",\"articleTitle\":\"「이름」 3.9 버전 업데이트 내용 안내\"},{\"articleTitle\":7}]",
                        MediaType.APPLICATION_JSON));
        service.tick();
        // 버전 공지가 하나도 없는 목록: 받기는 받았다
        assertThat(service.versions().versions()).isEmpty();
        assertThat(service.versions().checkedAt()).isEqualTo(now);
        server.verify();
    }

    private void loadAll() {
        expectMenu();
        expectArticle(5784);
        expectArticle(5572);
        expectArticle(5358);
        service.tick();
        server.verify();
        server.reset();
    }

    /** 자료의 목록에서 버전 공지만 골라(또는 더해) 만든 목록 */
    private static String menu(java.util.function.IntPredicate keep, String... extra) {
        tools.jackson.databind.node.ArrayNode out = tools.jackson.databind.json.JsonMapper.shared().createArrayNode();
        for (tools.jackson.databind.JsonNode item : tools.jackson.databind.json.JsonMapper.shared().readTree(resource("wuwa-menu.json"))) {
            if (keep.test(item.path("articleId").asInt())) {
                out.add(item);
            }
        }
        for (int i = 0; i + 1 < extra.length; i += 2) {
            out.addObject().put("articleId", Integer.parseInt(extra[i])).put("articleTitle", extra[i + 1]);
        }
        return out.toString();
    }

    private void expectMenu(String body) {
        server.expect(requestTo(BASE + "/ArticleMenu.json")).andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }

    @Test
    void keepsWhatItHadWhenTheListComesBackEmptyOrOlder() {
        loadAll();
        Instant first = now;
        // 버전 공지가 하나도 없는 목록, 모양이 다른 목록, 가진 것보다 옛 버전만 있는 목록
        for (String body : new String[] { "[]", "{\"not\":\"a list\"}", menu(id -> id == 1860), menu(id -> id == 5358) }) {
            now = now.plus(Duration.ofHours(7));
            expectMenu(body);

            service.tick();

            assertThat(service.versions().versions()).extracting(GameVersion::label).containsExactly("3.8", "3.7", "3.6");
            assertThat(service.versions().checkedAt()).isEqualTo(first);
            assertThat(service.versions().stale()).isTrue();
            server.verify();
            server.reset();
        }
    }

    @Test
    void dropsVersionsBehindAGapInTheList() {
        // 3.7 공지가 목록에 없으면 3.6을 3.8 앞에 이어 붙이지 않는다 (두 버전 길이가 된다)
        expectMenu(menu(id -> id == 5784 || id == 5358 || id == 1860));
        expectArticle(5784);
        expectArticle(5358);

        service.tick();

        assertThat(service.versions().versions()).extracting(GameVersion::label).containsExactly("3.8");
        server.verify();
    }

    @Test
    void usesTheOldCopyOfTheNewestNoticeButKeepsTrying() {
        loadAll();
        Instant first = now;
        now = now.plus(Duration.ofHours(7));
        expectMenu();
        server.expect(requestTo(BASE + "/article/5784.json")).andRespond(withServerError());

        service.tick();

        assertThat(service.versions().versions()).hasSize(3);
        assertThat(service.versions().checkedAt()).isEqualTo(first);
        assertThat(service.versions().stale()).isTrue();
        server.verify();
        server.reset();
        // 받는 간격을 기다리지 않고 다음 확인 때 다시 해 본다
        now = now.plus(Duration.ofMinutes(10));
        expectMenu();
        expectArticle(5784);
        service.tick();
        assertThat(service.versions().stale()).isFalse();
        assertThat(service.versions().checkedAt()).isEqualTo(now);
        server.verify();
    }

    @Test
    void readsAnEarlierNoticeOfTheSameVersionWhenTheLatestCannotBeRead() {
        // 같은 버전의 안내가 나중에 하나 더 올라왔는데 읽을 수 없는 글이면 앞의 것을 쓴다
        expectMenu(menu(id -> true, "9999", "「아득한 꿈속, 잔잔히 스러진 백합」 3.8 버전 내용 안내"));
        server.expect(requestTo(BASE + "/article/9999.json"))
                .andRespond(withSuccess("{\"articleTitle\":\"x\",\"articleContent\":\"<p>시간은 나중에 알려 드려요</p>\"}", MediaType.APPLICATION_JSON));
        expectArticle(5784);
        expectArticle(5572);
        expectArticle(5358);

        service.tick();

        assertThat(service.versions().versions()).extracting(GameVersion::label).containsExactly("3.8", "3.7", "3.6");
        assertThat(service.versions().versions().get(0).endsAt()).isEqualTo(Instant.parse("2026-12-21T20:00:00Z"));
        server.verify();
    }

    @Test
    void asksEarlyOnceTheNewestVersionShouldHaveEnded() {
        expectMenu();
        expectArticle(5784);
        expectArticle(5572);
        expectArticle(5358);
        now = Instant.parse("2026-12-21T19:00:00Z");
        service.tick();
        now = Instant.parse("2026-12-21T20:10:00Z");
        server.reset();
        expectMenu();
        expectArticle(5784);

        service.tick();

        server.verify();
    }
}
