package io.github.mb8019.warpluck.gacha;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseActions;
import org.springframework.web.client.RestClient;

import io.github.mb8019.warpluck.TestFixtures;
import io.github.mb8019.warpluck.config.UserFacingException;
import io.github.mb8019.warpluck.game.Game;

class KuroGachaClientTest {

    private static final Game GAME = Game.WUTHERING_WAVES;
    private static final String API = "https://kuro.test/gacha/record/query";

    private MockRestServiceServer server;
    private KuroGachaClient client;
    private KuroLink link;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new KuroGachaClient(builder.build(), TestFixtures.properties());
        link = client.parseUrl(KuroLinkTest.GLOBAL);
    }

    private static String item(String time, String id, String name, int quality) {
        return """
                {"cardPoolType":"캐릭터 이벤트 튜닝","resourceId":%s,"qualityLevel":%d,"resourceType":"공명자","name":"%s","count":1,"time":"%s"}"""
                .formatted(id, quality, name, time);
    }

    private static String ok(String... items) {
        return "{\"code\":0,\"message\":\"success\",\"data\":[" + String.join(",", items) + "]}";
    }

    private ResponseActions expectPool(String poolType) {
        return server.expect(requestTo(API))
                .andExpect(method(HttpMethod.POST))
                // 길이 없이(chunked) 보내면 본문을 못 읽는 서버가 있어서 Content-Length를 꼭 붙인다
                .andExpect(request -> assertThat(request.getHeaders().getContentLength()).isPositive())
                .andExpect(jsonPath("$.cardPoolType").value(Integer.parseInt(poolType)))
                .andExpect(jsonPath("$.playerId").value("500123456"))
                .andExpect(jsonPath("$.recordId").value("6f1a2b3c4d5e6f708192a3b4c5d6e7f8"))
                .andExpect(jsonPath("$.cardPoolId").value("917dfa695d6c6634ee4e972bb9168f6a"))
                .andExpect(jsonPath("$.serverId").value("591d6af3a3090d8ea00d8f86cf6d7501"))
                .andExpect(jsonPath("$.languageCode").value("ko"));
    }

    private void emptyFrom(int index) {
        List<io.github.mb8019.warpluck.game.BannerType> banners = GAME.banners();
        for (int i = index; i < banners.size(); i++) {
            expectPool(banners.get(i).queryValue()).andRespond(withSuccess(ok(), MediaType.APPLICATION_JSON));
        }
    }

    @Test
    void asksEveryBannerTypeAndOrdersRecordsByTime() {
        // 최신순 응답: 10연차(같은 초) 둘과 그 전 단챠 하나
        expectPool("1").andRespond(withSuccess(ok(
                item("2026-10-20 12:00:05", "1102", "산화", 4),
                item("2026-10-20 12:00:05", "1404", "기염", 5),
                item("2026-10-20 11:59:00", "21010013", "흑야의 대검 · 현명", 3)), MediaType.APPLICATION_JSON));
        emptyFrom(1);
        List<FetchProgress> progress = new ArrayList<>();

        FetchResult result = client.fetchAll(GAME, link, progress::add);

        server.verify();
        assertThat(result.records()).extracting(GachaRecord::name).containsExactly("흑야의 대검 · 현명", "기염", "산화");
        assertThat(result.records()).extracting(GachaRecord::uid).containsOnly("500123456");
        assertThat(result.records()).extracting(GachaRecord::gachaType).containsOnly("1");
        assertThat(result.records().get(1).itemId()).isEqualTo("1404");
        assertThat(result.records().get(1).rank()).isEqualTo(5);
        // id = 시각(초) × 10000 + 배너 종류 × 100 + 같은 초 안의 순서
        long second = java.time.LocalDateTime.of(2026, 10, 20, 12, 0, 5).toEpochSecond(java.time.ZoneOffset.UTC);
        assertThat(result.records().get(1).id()).isEqualTo(Long.toString(second * 10_000 + 100));
        assertThat(result.records().get(2).id()).isEqualTo(Long.toString(second * 10_000 + 101));
        assertThat(result.records()).isSortedAccordingTo(GachaRecord.CHRONOLOGICAL);
        assertThat(result.truncated()).isFalse();
        assertThat(progress).hasSize(GAME.banners().size());
        assertThat(progress.getLast().bannerCount()).isEqualTo(GAME.banners().size());
    }

    @Test
    void sameRecordsGetTheSameIdsEveryTime() {
        // 저장한 기록과 합칠 때 id로 겹침을 보므로, 다시 받아도 같은 id여야 한다
        String body = ok(item("2026-10-20 12:00:05", "1102", "산화", 4), item("2026-10-20 12:00:05", "1102", "산화", 4));
        for (int round = 0; round < 2; round++) {
            expectPool("1").andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
            emptyFrom(1);
        }

        List<String> first = client.fetchAll(GAME, link, FetchProgress.Listener.NONE).records().stream().map(GachaRecord::id).toList();
        List<String> second = client.fetchAll(GAME, link, FetchProgress.Listener.NONE).records().stream().map(GachaRecord::id).toList();

        assertThat(first).hasSize(2).doesNotHaveDuplicates().isEqualTo(second);
    }

    @Test
    void expandsCountAndKeepsBannersApart() {
        expectPool("1").andRespond(withSuccess(ok(), MediaType.APPLICATION_JSON));
        expectPool("2").andRespond(withSuccess(ok("""
                {"resourceId":"21010013","qualityLevel":"3","resourceType":"무기","name":"흑야의 대검 · 현명","count":"2","time":"2026-10-20 12:00:05"}"""),
                MediaType.APPLICATION_JSON));
        emptyFrom(2);

        List<GachaRecord> records = client.fetchAll(GAME, link, FetchProgress.Listener.NONE).records();

        // 숫자가 문자열로 와도 읽고, count 2는 두 번 뽑은 것으로 센다
        assertThat(records).hasSize(2).extracting(GachaRecord::gachaType).containsOnly("2");
        assertThat(records).extracting(GachaRecord::rank).containsOnly(3);
        assertThat(records).extracting(GachaRecord::id).doesNotHaveDuplicates();
    }

    @Test
    void expiredLinkIsExplained() {
        expectPool("1").andRespond(withSuccess("{\"code\":-1,\"message\":\"record id expired\",\"data\":null}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.fetchAll(GAME, link, FetchProgress.Listener.NONE))
                .isInstanceOfSatisfying(UserFacingException.class, e -> {
                    assertThat(e.status()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(e.getMessage()).contains("만료").contains("튜닝 기록");
                });
    }

    @Test
    void skipsBannerTypesTheServerRejectsLater() {
        expectPool("1").andRespond(withSuccess(ok(item("2026-10-20 12:00:05", "1404", "기염", 5)), MediaType.APPLICATION_JSON));
        expectPool("2").andRespond(withSuccess("{\"code\":-1,\"message\":\"unsupported\",\"data\":null}", MediaType.APPLICATION_JSON));
        emptyFrom(2);

        assertThat(client.fetchAll(GAME, link, FetchProgress.Listener.NONE).records()).hasSize(1);
        server.verify();
    }

    @Test
    void serverErrorsAreGatewayErrors() {
        expectPool("1").andRespond(withServerError());

        assertThatThrownBy(() -> client.fetchAll(GAME, link, FetchProgress.Listener.NONE))
                .isInstanceOfSatisfying(UserFacingException.class, e -> assertThat(e.status()).isEqualTo(HttpStatus.BAD_GATEWAY));
    }

    @Test
    void unexpectedTimeFormatIsAGatewayError() {
        expectPool("1").andRespond(withSuccess(ok(item("20/10/2026", "1404", "기염", 5)), MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.fetchAll(GAME, link, FetchProgress.Listener.NONE))
                .isInstanceOfSatisfying(UserFacingException.class, e -> assertThat(e.status()).isEqualTo(HttpStatus.BAD_GATEWAY));
    }

    @Test
    void chinaLinksGoToTheChinaApi() {
        KuroLink china = new KuroLink(true, "100123456", "s", "r", "c", "zh-Hans");
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer cn = MockRestServiceServer.bindTo(builder).build();
        KuroGachaClient cnClient = new KuroGachaClient(builder.build(), TestFixtures.properties());
        for (int i = 0; i < GAME.banners().size(); i++) {
            cn.expect(requestTo("https://kuro-cn.test/gacha/record/query")).andRespond(withSuccess(ok(), MediaType.APPLICATION_JSON));
        }

        assertThat(cnClient.fetchAll(GAME, china, FetchProgress.Listener.NONE).records()).isEmpty();
        cn.verify();
    }
}
