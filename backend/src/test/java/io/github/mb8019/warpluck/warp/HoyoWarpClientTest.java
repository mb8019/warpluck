package io.github.mb8019.warpluck.warp;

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

class HoyoWarpClientTest {

    private static final String URL = "https://public-operation-hkrpg-sg.hoyoverse.com/common/gacha_record/api/getGachaLog"
            + "?authkey_ver=1&authkey=abc%2Bdef&game_biz=hkrpg_global&lang=ko-kr";

    private MockRestServiceServer server;
    private HoyoWarpClient client;
    private WarpUrl url;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new HoyoWarpClient(builder.build(), TestFixtures.properties());
        url = client.parseUrl(URL);
    }

    @Test
    void followsEndIdUntilShortPage() {
        server.expect(requestTo(containsString("end_id=0"))).andRespond(page(100, 20));
        server.expect(requestTo(containsString("end_id=81"))).andRespond(page(80, 20));
        server.expect(requestTo(containsString("end_id=61"))).andRespond(page(60, 3));

        List<WarpRecord> records = client.fetchPool(url, GachaPool.CHARACTER_EVENT);

        assertThat(records).hasSize(43);
        assertThat(records.getFirst().id()).isEqualTo("100");
        assertThat(records.getFirst().rank()).isEqualTo(3);
        server.verify();
    }

    @Test
    void sendsOriginalAuthkeyUntouched() {
        server.expect(requestTo(containsString("authkey=abc%2Bdef"))).andRespond(page(10, 0));

        client.fetchPool(url, GachaPool.STANDARD);

        server.verify();
    }

    @Test
    void retriesWhenServerSaysTooFrequent() {
        server.expect(requestTo(containsString("gacha_type=12"))).andRespond(json("{\"retcode\":-110,\"message\":\"visit too frequently\",\"data\":null}"));
        server.expect(requestTo(containsString("gacha_type=12"))).andRespond(page(5, 2));

        assertThat(client.fetchPool(url, GachaPool.LIGHT_CONE_EVENT)).hasSize(2);
    }

    @Test
    void explainsExpiredAuthkey() {
        server.expect(requestTo(containsString("gacha_type=11"))).andRespond(json("{\"retcode\":-101,\"message\":\"authkey timeout\",\"data\":null}"));

        assertThatThrownBy(() -> client.fetchPool(url, GachaPool.CHARACTER_EVENT))
                .isInstanceOfSatisfying(UserFacingException.class, e -> {
                    assertThat(e.status()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(e.getMessage()).contains("만료");
                });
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
