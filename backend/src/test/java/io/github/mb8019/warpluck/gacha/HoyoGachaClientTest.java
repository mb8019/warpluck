package io.github.mb8019.warpluck.gacha;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import io.github.mb8019.warpluck.TestFixtures;
import io.github.mb8019.warpluck.config.UserFacingException;
import io.github.mb8019.warpluck.game.Game;

class HoyoGachaClientTest {

    private static final String URL = "https://public-operation-hkrpg-sg.hoyoverse.com/common/gacha_record/api/getGachaLog"
            + "?authkey_ver=1&authkey=abc%2Bdef&game_biz=hkrpg_global&lang=ko-kr";

    private MockRestServiceServer server;
    private HoyoGachaClient client;
    private GachaUrl url;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new HoyoGachaClient(builder.build(), TestFixtures.properties());
        url = client.parseUrl(Game.STAR_RAIL, URL);
    }

    @Test
    void followsEndIdUntilShortPage() {
        server.expect(requestTo(containsString("end_id=0"))).andRespond(page(100, 20));
        server.expect(requestTo(containsString("end_id=81"))).andRespond(page(80, 20));
        server.expect(requestTo(containsString("end_id=61"))).andRespond(page(60, 3));

        List<GachaRecord> records = fetch("CHARACTER_EVENT");

        assertThat(records).hasSize(43);
        assertThat(records.getFirst().id()).isEqualTo("100");
        assertThat(records.getFirst().rank()).isEqualTo(3);
        server.verify();
    }

    @Test
    void tagsRecordsWithTheQueriedBanner() {
        // 응답의 gacha_type(11)이 조회한 배너(정규 워프 1)의 값이 아니면 조회한 배너로 맞춘다
        server.expect(requestTo(containsString("gacha_type=1&"))).andRespond(page(10, 2));

        assertThat(fetch("STANDARD")).extracting(GachaRecord::gachaType).containsOnly("1");
    }

    @Test
    void reportsProgressForEveryBanner() {
        for (int i = 0; i < Game.STAR_RAIL.banners().size(); i++) {
            server.expect(requestTo(containsString("end_id=0"))).andRespond(page(100 - i * 10, 3));
        }
        List<FetchProgress> progress = new java.util.ArrayList<>();

        List<GachaRecord> records = client.fetchAll(Game.STAR_RAIL, url, progress::add);

        assertThat(records).hasSize(3 * Game.STAR_RAIL.banners().size());
        assertThat(progress).extracting(FetchProgress::bannerIndex).containsExactly(1, 2, 3, 4);
        assertThat(progress.getLast().totalRecords()).isEqualTo(9);
        server.verify();
    }

    @Test
    void sendsOriginalAuthkeyUntouched() {
        server.expect(requestTo(containsString("authkey=abc%2Bdef"))).andRespond(page(10, 0));

        fetch("STANDARD");

        server.verify();
    }

    @Test
    void retriesWhenServerSaysTooFrequent() {
        server.expect(requestTo(containsString("gacha_type=12"))).andRespond(json("{\"retcode\":-110,\"message\":\"visit too frequently\",\"data\":null}"));
        server.expect(requestTo(containsString("gacha_type=12"))).andRespond(page(5, 2));

        assertThat(fetch("LIGHT_CONE_EVENT")).hasSize(2);
    }

    @Test
    void explainsExpiredAuthkey() {
        server.expect(requestTo(containsString("gacha_type=11"))).andRespond(json("{\"retcode\":-101,\"message\":\"authkey timeout\",\"data\":null}"));

        assertThatThrownBy(() -> fetch("CHARACTER_EVENT"))
                .isInstanceOfSatisfying(UserFacingException.class, e -> {
                    assertThat(e.status()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(e.getMessage()).contains("만료");
                });
    }

    private List<GachaRecord> fetch(String bannerKey) {
        List<GachaRecord> out = new java.util.ArrayList<>();
        client.fetchBanner(Game.STAR_RAIL, url, TestFixtures.banner(Game.STAR_RAIL, bannerKey), 1, out, FetchProgress.Listener.NONE);
        return out;
    }

    /** id가 firstId부터 1씩 줄어드는 최신순 페이지 (API는 최신 기록부터 준다) */
    private static org.springframework.test.web.client.ResponseCreator page(int firstId, int count) {
        String items = IntStream.range(0, count)
                .mapToObj(i -> """
                        {"uid":"812345678","gacha_id":"2001","gacha_type":"11","item_id":"20000","count":"1",
                         "time":"2026-05-01 12:00:00","name":"광추","lang":"ko-kr","item_type":"광추","rank_type":"3",
                         "id":"%d"}""".formatted(firstId - i))
                .collect(Collectors.joining(","));
        return json("{\"retcode\":0,\"message\":\"OK\",\"data\":{\"page\":\"1\",\"size\":\"20\",\"list\":[" + items
                + "],\"region\":\"prod_official_asia\",\"region_time_zone\":8}}");
    }

    private static org.springframework.test.web.client.ResponseCreator json(String body) {
        return withSuccess(body, MediaType.APPLICATION_JSON);
    }
}
