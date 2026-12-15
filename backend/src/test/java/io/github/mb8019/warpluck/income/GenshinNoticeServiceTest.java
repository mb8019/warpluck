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
import java.util.function.Predicate;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

class GenshinNoticeServiceTest {

    private static final String BASE = "https://hoyolab.test";
    private static final String LIST = BASE + "/community/post/wapi/getNewsList?gids=2&page_size=50&type=1";
    private static final HoyoIncomeProperties PROPERTIES = new HoyoIncomeProperties(true, true, BASE + "/", 3, Duration.ofHours(6), Duration.ofMinutes(10),
            Duration.ofSeconds(1));
    private static final Instant END_72 = Instant.parse("2026-12-15T22:00:00Z");

    private MockRestServiceServer server;
    private GenshinNoticeService service;
    private Instant now = Instant.parse("2026-12-15T02:00:00Z");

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
        service = new GenshinNoticeService(builder.build(), PROPERTIES, clock);
    }

    private static byte[] resource(String name) {
        try (InputStream in = GenshinNoticeServiceTest.class.getClassLoader().getResourceAsStream("income/" + name)) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 자료의 목록에서 고른(또는 더한) 글로 만든 목록 */
    private static String list(Predicate<String> keep, String... extra) {
        ObjectNode root = (ObjectNode) JsonMapper.shared().readTree(resource("genshin-list.json"));
        ArrayNode out = JsonMapper.shared().createArrayNode();
        for (JsonNode item : root.path("data").path("list")) {
            if (keep.test(item.path("post").path("post_id").asString(""))) {
                out.add(item);
            }
        }
        for (int i = 0; i + 2 < extra.length; i += 3) {
            out.addObject().putObject("post").put("post_id", extra[i]).put("created_at", Long.parseLong(extra[i + 1])).put("subject", extra[i + 2]);
        }
        ((ObjectNode) root.path("data")).set("list", out);
        return root.toString();
    }

    private void expectList() {
        expectList(new String(resource("genshin-list.json"), java.nio.charset.StandardCharsets.UTF_8));
    }

    private void expectList(String body) {
        server.expect(requestTo(LIST)).andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }

    private void expectPost(int id) {
        server.expect(requestTo(BASE + "/community/post/wapi/getPostFull?post_id=" + id))
                .andRespond(withSuccess(resource("genshin-post-" + id + ".json"), MediaType.APPLICATION_JSON));
    }

    private void failPost(int id) {
        server.expect(requestTo(BASE + "/community/post/wapi/getPostFull?post_id=" + id)).andRespond(withServerError());
    }

    private void loadAll() {
        expectList();
        expectPost(47306125);
        expectPost(46791577);
        expectPost(46233468);
        expectPost(47787792);
        service.tick();
        server.verify();
        server.reset();
    }

    @Test
    void readsTheNewestThreeVersionsAndWhenTheNewestEnds() {
        loadAll();

        KnownVersions known = service.versions();
        assertThat(known.checkedAt()).isEqualTo(now);
        assertThat(known.stale()).isFalse();
        assertThat(known.versions()).extracting(GameVersion::label).containsExactly("7.2", "7.1", "7.0");
        // 가장 새 버전은 다음 버전의 점검 예고에 적힌 때에 끝난다 (어림이 아니다)
        assertThat(known.versions().get(0).endsAt()).isEqualTo(END_72);
        assertThat(known.versions().get(0).estimatedEnd()).isFalse();
        assertThat(known.versions().get(1).endsAt()).isEqualTo(known.versions().get(0).startsAt());
        assertThat(known.versions().get(2).endsAt()).isEqualTo(known.versions().get(1).startsAt());
    }

    @Test
    void waitsForTheNextCheckAndThenRereadsOnlyTheNewestNoticeAndThePreview() {
        loadAll();
        now = now.plus(Duration.ofHours(5));
        service.tick();
        server.verify();

        now = now.plus(Duration.ofHours(2));
        expectList();
        expectPost(47306125);
        expectPost(47787792);
        service.tick();

        assertThat(service.versions().checkedAt()).isEqualTo(now);
        assertThat(service.versions().versions()).hasSize(3);
        server.verify();
    }

    @Test
    void withoutAPreviewTheNewestEndIsUnknown() {
        expectList(list(id -> !id.equals("47787792")));
        expectPost(47306125);
        expectPost(46791577);
        expectPost(46233468);

        service.tick();

        assertThat(service.versions().versions().get(0).endsAt()).isNull();
        assertThat(service.versions().stale()).isFalse();
        server.verify();
    }

    @Test
    void keepsTheEndAndThePastVersionsItHadWhenTheListComesBackThinner() {
        loadAll();
        now = now.plus(Duration.ofHours(7));
        // 점검 예고와 7.0 안내가 목록에서 빠져서 왔다
        expectList(list(id -> !id.equals("47787792") && !id.equals("46233468")));
        expectPost(47306125);

        service.tick();

        assertThat(service.versions().versions()).extracting(GameVersion::label).containsExactly("7.2", "7.1", "7.0");
        assertThat(service.versions().versions().get(0).endsAt()).isEqualTo(END_72);
        assertThat(service.versions().versions().get(0).estimatedEnd()).isFalse();
        server.verify();
    }

    @Test
    void keepsTheEndItHadWhenThePreviewCannotBeReadAndTriesAgain() {
        loadAll();
        now = now.plus(Duration.ofHours(7));
        expectList();
        expectPost(47306125);
        failPost(47787792);

        service.tick();

        assertThat(service.versions().versions().get(0).endsAt()).isEqualTo(END_72);
        server.verify();
        server.reset();
        // 받는 간격을 기다리지 않고 다음 확인 때 다시 해 본다
        now = now.plus(Duration.ofMinutes(10));
        expectList();
        expectPost(47306125);
        expectPost(47787792);
        service.tick();
        server.verify();
    }

    @Test
    void keepsWhatItHadWhenTheListFailsOrComesBackEmptyOrOlder() {
        loadAll();
        Instant first = now;
        for (String body : new String[] { null, "{\"retcode\":-1}", "[]", list(id -> false), list(id -> id.equals("46233468")) }) {
            now = now.plus(Duration.ofHours(7));
            if (body == null) {
                server.expect(requestTo(LIST)).andRespond(withServerError());
            } else {
                expectList(body);
            }

            service.tick();

            assertThat(service.versions().versions()).extracting(GameVersion::label).containsExactly("7.2", "7.1", "7.0");
            assertThat(service.versions().checkedAt()).isEqualTo(first);
            assertThat(service.versions().stale()).isTrue();
            server.verify();
            server.reset();
        }
    }

    @Test
    void changesNothingWhenANoticeIsMissing() {
        expectList();
        expectPost(47306125);
        failPost(46791577);

        service.tick();

        assertThat(service.versions().versions()).isEmpty();
        assertThat(service.versions().checkedAt()).isNull();
        server.verify();
    }

    @Test
    void usesTheOldCopyOfTheNewestNoticeButKeepsTrying() {
        loadAll();
        Instant first = now;
        now = now.plus(Duration.ofHours(7));
        expectList();
        failPost(47306125);
        expectPost(47787792);

        service.tick();

        assertThat(service.versions().versions()).hasSize(3);
        assertThat(service.versions().checkedAt()).isEqualTo(first);
        assertThat(service.versions().stale()).isTrue();
        server.verify();
    }

    @Test
    void dropsVersionsBehindAGapInTheList() {
        // 7.1 안내가 목록에 없으면 7.0을 7.2 앞에 이어 붙이지 않는다 (두 버전 길이가 된다)
        expectList(list(id -> !id.equals("46791577")));
        expectPost(47306125);
        expectPost(46233468);
        expectPost(47787792);

        service.tick();

        assertThat(service.versions().versions()).extracting(GameVersion::label).containsExactly("7.2");
        server.verify();
    }

    @Test
    void readsAnEarlierNoticeOfTheSameVersionWhenTheLatestCannotBeRead() {
        expectList(list(id -> true, "99999999", "1793800000", "7.2 버전 「종말의 서막」 업데이트 안내"));
        server.expect(requestTo(BASE + "/community/post/wapi/getPostFull?post_id=99999999")).andRespond(withSuccess(
                "{\"retcode\":0,\"data\":{\"post\":{\"post\":{\"content\":\"<p>시간은 나중에 알려 드려요</p>\"}}}}", MediaType.APPLICATION_JSON));
        expectPost(47306125);
        expectPost(46791577);
        expectPost(46233468);
        expectPost(47787792);

        service.tick();

        assertThat(service.versions().versions()).extracting(GameVersion::label).containsExactly("7.2", "7.1", "7.0");
        server.verify();
    }

    @Test
    void survivesOddPosts() {
        expectList("{\"retcode\":0,\"data\":{\"list\":[1,null,\"x\",{\"post\":{\"post_id\":\"../x\",\"created_at\":5,\"subject\":\"7.9 버전 「이름」 업데이트 안내\"}},"
                + "{\"post\":{\"post_id\":\"5\",\"created_at\":\"x\",\"subject\":7}},{\"post\":null}]}}");
        service.tick();
        assertThat(service.versions().versions()).isEmpty();
        assertThat(service.versions().checkedAt()).isEqualTo(now);
        server.verify();
    }

    @Test
    void asksEarlyOnceTheNewestVersionShouldHaveEnded() {
        loadAll();
        now = END_72.plus(Duration.ofMinutes(10));
        expectList();
        expectPost(47306125);
        expectPost(47787792);

        service.tick();

        server.verify();
    }

    @Test
    void doesNothingWhenTurnedOff() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer none = MockRestServiceServer.bindTo(builder).build();
        GenshinNoticeService off = new GenshinNoticeService(builder.build(),
                new HoyoIncomeProperties(false, false, BASE, 3, null, null, null), Clock.systemUTC());
        off.tick();
        none.verify();
        assertThat(off.versions().versions()).isEmpty();
    }
}
