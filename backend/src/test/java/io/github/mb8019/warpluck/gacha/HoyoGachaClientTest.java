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
import io.github.mb8019.warpluck.config.WarpLuckProperties;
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
    void followsEndIdUntilEmptyPage() {
        server.expect(requestTo(containsString("end_id=0"))).andRespond(page(100, 20));
        server.expect(requestTo(containsString("end_id=81"))).andRespond(page(80, 20));
        server.expect(requestTo(containsString("end_id=61"))).andRespond(page(60, 3));
        server.expect(requestTo(containsString("end_id=58"))).andRespond(page(0, 0));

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
        server.expect(requestTo(containsString("end_id=9"))).andRespond(page(0, 0));

        assertThat(fetch("STANDARD")).extracting(GachaRecord::gachaType).containsOnly("1");
    }

    @Test
    void reportsProgressForEveryBanner() {
        for (int i = 0; i < Game.STAR_RAIL.banners().size(); i++) {
            server.expect(requestTo(containsString("end_id=0"))).andRespond(page(100 - i * 10, 3));
            server.expect(requestTo(containsString("end_id=" + (98 - i * 10)))).andRespond(page(0, 0));
        }
        List<FetchProgress> progress = new java.util.ArrayList<>();

        List<GachaRecord> records = client.fetchAll(Game.STAR_RAIL, url, progress::add).records();

        assertThat(records).hasSize(3 * Game.STAR_RAIL.banners().size());
        // 페이지마다 알린다 (배너마다 기록 페이지 + 끝을 확인하는 빈 페이지)
        assertThat(progress.stream().map(FetchProgress::bannerIndex).distinct().toList())
                .containsExactlyElementsOf(IntStream.rangeClosed(1, Game.STAR_RAIL.banners().size()).boxed().toList());
        assertThat(progress.getLast().page()).isEqualTo(2);
        assertThat(progress.getLast().totalRecords()).isEqualTo(3 * Game.STAR_RAIL.banners().size());
        server.verify();
    }

    @Test
    void queriesEveryZenlessChannelIncludingRescreening() {
        // 독점 재개봉(102)·W-엔진의 메아리(103)도 따로 조회해야 그 기록이 빠지지 않는다
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer zzzServer = MockRestServiceServer.bindTo(builder).build();
        HoyoGachaClient zzz = new HoyoGachaClient(builder.build(), TestFixtures.properties());
        GachaUrl zzzUrl = zzz.parseUrl(Game.ZZZ, "https://public-operation-nap-sg.hoyoverse.com/common/gacha_record/api/getGachaLog"
                + "?authkey_ver=1&init_log_gacha_base_type=2&authkey=abc&game_biz=nap_global&gacha_type=2001&real_gacha_type=2&lang=ko-kr");
        List<String> channels = List.of("2", "3", "102", "103", "1", "5");
        for (int i = 0; i < channels.size(); i++) {
            zzzServer.expect(requestTo(org.hamcrest.Matchers.allOf(
                            containsString("real_gacha_type=" + channels.get(i) + "&"),
                            org.hamcrest.Matchers.not(containsString("&gacha_type=")),
                            // 쪽 번호는 보내지 않고 end_id로만 넘긴다
                            org.hamcrest.Matchers.not(containsString("page=")))))
                    .andRespond(page(1000 - i * 100, 2));
            zzzServer.expect(requestTo(containsString("end_id=" + (999 - i * 100)))).andRespond(page(0, 0));
        }

        List<GachaRecord> records = zzz.fetchAll(Game.ZZZ, zzzUrl, FetchProgress.Listener.NONE).records();

        assertThat(records).extracting(GachaRecord::gachaType)
                .containsExactly("2", "2", "3", "3", "102", "102", "103", "103", "1", "1", "5", "5");
        zzzServer.verify();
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
        server.expect(requestTo(containsString("end_id=4"))).andRespond(page(0, 0));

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

    @Test
    void readsGenshinRecordsThatAlsoCarryOpGachaType() {
        // 원신 6.6부터 기록에 op_gacha_type이 같이 오고, Lightrace 기원(6.7~)은 gacha_type 500 + op_gacha_type 5001로 온다.
        // 묶음 기원을 조회하면 같이 오며 천장도 같이 쓴다
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer genshin = MockRestServiceServer.bindTo(builder).build();
        HoyoGachaClient genshinClient = new HoyoGachaClient(builder.build(), TestFixtures.properties());
        GachaUrl genshinUrl = genshinClient.parseUrl(Game.GENSHIN, "https://public-operation-hk4e-sg.hoyoverse.com/gacha_info/api/getGachaLog"
                + "?authkey_ver=1&authkey=abc&game_biz=hk4e_global&lang=ko-kr");
        genshin.expect(requestTo(containsString("gacha_type=500"))).andRespond(json("""
                {"retcode":0,"data":{"list":[
                  {"uid":"812345678","gacha_type":"500","op_gacha_type":"5001","item_id":"","count":"1","time":"2026-07-02 12:00:00",
                   "name":"야에 미코","lang":"ko-kr","item_type":"캐릭터","rank_type":"5","id":"1782000000000000002"},
                  {"uid":"812345678","gacha_type":"500","op_gacha_type":"500","item_id":"","count":"1","time":"2026-06-02 12:00:00",
                   "name":"각청","lang":"ko-kr","item_type":"캐릭터","rank_type":"5","id":"1781000000000000001"}]}}"""));
        genshin.expect(requestTo(containsString("end_id=1781000000000000001"))).andRespond(json("{\"retcode\":0,\"data\":{\"list\":[]}}"));

        List<GachaRecord> out = new java.util.ArrayList<>();
        HoyoGachaClient.Stop stop = genshinClient.fetchBanner(Game.GENSHIN, genshinUrl, TestFixtures.banner(Game.GENSHIN, "CHRONICLED"), 1, out,
                FetchProgress.Listener.NONE, HoyoGachaClient.SavedRecords.NONE);

        assertThat(stop).isEqualTo(HoyoGachaClient.Stop.END);
        assertThat(out).extracting(GachaRecord::name).containsExactly("야에 미코", "각청");
        assertThat(out).extracting(GachaRecord::gachaType).containsOnly("500");
        genshin.verify();
    }

    @Test
    void stopsWhenPagingDoesNotAdvance() {
        // end_id를 무시하고 같은 페이지를 계속 주는 서버: 끝없이 요청하지 않고 중복 없이 멈춘다
        server.expect(requestTo(containsString("end_id=0"))).andRespond(page(100, 20));
        server.expect(requestTo(containsString("end_id=81"))).andRespond(page(100, 20));

        List<GachaRecord> records = new java.util.ArrayList<>();
        HoyoGachaClient.Stop stop = client.fetchBanner(Game.STAR_RAIL, url, TestFixtures.banner(Game.STAR_RAIL, "CHARACTER_EVENT"), 1,
                records, FetchProgress.Listener.NONE, HoyoGachaClient.SavedRecords.NONE);

        assertThat(records).hasSize(20);
        assertThat(records).extracting(GachaRecord::id).doesNotHaveDuplicates();
        // 빈 페이지까지 못 받았으니 더 오래된 기록이 남았을 수 있다: 첫 뽑기부터 있다고 보거나 다시 받기를 끝내면 안 된다
        assertThat(stop).isEqualTo(HoyoGachaClient.Stop.TRUNCATED);
        server.verify();
    }

    @Test
    void dropsDuplicateIdsAcrossPages() {
        server.expect(requestTo(containsString("end_id=0"))).andRespond(page(100, 20));
        server.expect(requestTo(containsString("end_id=81"))).andRespond(page(82, 5));
        server.expect(requestTo(containsString("end_id=78"))).andRespond(page(0, 0));

        assertThat(fetch("CHARACTER_EVENT")).hasSize(23).extracting(GachaRecord::id).doesNotHaveDuplicates();
    }

    @Test
    void toleratesMissingGachaTypeButRejectsMalformedRecords() {
        server.expect(requestTo(containsString("end_id=0"))).andRespond(json("""
                {"retcode":0,"data":{"list":[{"uid":"812345678","id":"5","rank_type":"3","item_id":"20000"}]}}"""));
        server.expect(requestTo(containsString("end_id=5"))).andRespond(page(0, 0));
        assertThat(fetch("CHARACTER_EVENT")).singleElement().extracting(GachaRecord::gachaType).isEqualTo("11");

        server.reset();
        server.expect(requestTo(containsString("end_id=0"))).andRespond(json("""
                {"retcode":0,"data":{"list":[{"uid":"812345678","id":"12ab","gacha_type":"11","rank_type":"3"}]}}"""));
        assertThatThrownBy(() -> fetch("CHARACTER_EVENT"))
                .isInstanceOfSatisfying(UserFacingException.class, e -> assertThat(e.status()).isEqualTo(HttpStatus.BAD_GATEWAY));
    }

    @Test
    void hidesUpstreamMessageOfUnknownRetcode() {
        server.expect(requestTo(containsString("end_id=0"))).andRespond(json("{\"retcode\":-999,\"message\":null,\"data\":null}"));

        assertThatThrownBy(() -> fetch("CHARACTER_EVENT"))
                .isInstanceOfSatisfying(UserFacingException.class, e -> assertThat(e.getMessage())
                        .isEqualTo("호요버스 서버 오류 (retcode -999). 잠시 후 다시 시도해 주세요."));
    }

    @Test
    void reportsTruncationAtMaxPages() {
        WarpLuckProperties base = TestFixtures.properties();
        WarpLuckProperties twoPages = new WarpLuckProperties(base.standardPools(),
                new WarpLuckProperties.Hoyo(base.hoyo().allowedHostSuffixes(), java.time.Duration.ZERO, base.hoyo().timeout(), 2, 5),
                base.kuro(), base.ai(), base.enka());
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer limited = MockRestServiceServer.bindTo(builder).build();
        HoyoGachaClient small = new HoyoGachaClient(builder.build(), twoPages);
        limited.expect(requestTo(containsString("end_id=0"))).andRespond(page(100, 20));
        limited.expect(requestTo(containsString("end_id=81"))).andRespond(page(80, 20));

        List<GachaRecord> out = new java.util.ArrayList<>();
        HoyoGachaClient.Stop stop = small.fetchBanner(Game.STAR_RAIL, small.parseUrl(Game.STAR_RAIL, URL),
                TestFixtures.banner(Game.STAR_RAIL, "CHARACTER_EVENT"), 1, out, FetchProgress.Listener.NONE,
                HoyoGachaClient.SavedRecords.NONE);

        assertThat(stop).isEqualTo(HoyoGachaClient.Stop.TRUNCATED);
        assertThat(out).hasSize(40);
    }

    @Test
    void stopsAfterThePageThatReachesSavedRecords() {
        // 70번까지 저장돼 있으면 70번이 든 두 번째 페이지까지만 받는다 (겹치는 기록이 있어야 빈틈이 없다고 확인된다)
        server.expect(requestTo(containsString("end_id=0"))).andRespond(page(100, 20));
        server.expect(requestTo(containsString("end_id=81"))).andRespond(page(80, 20));
        HoyoGachaClient.SavedRecords saved = record -> Long.parseLong(record.id()) <= 70;

        List<GachaRecord> out = new java.util.ArrayList<>();
        HoyoGachaClient.Stop stop = client.fetchBanner(Game.STAR_RAIL, url, TestFixtures.banner(Game.STAR_RAIL, "CHARACTER_EVENT"),
                1, out, FetchProgress.Listener.NONE, saved);

        assertThat(stop).isEqualTo(HoyoGachaClient.Stop.SAVED);
        assertThat(out).hasSize(40);
        server.verify();
    }

    @Test
    void stopsAtSavedRecordsOnAShortPageToo() {
        // 짧은 페이지라도 저장된 기록(77번)에 닿으면 거기서 멈춘다 (그보다 오래된 기록은 이미 저장돼 있다)
        server.expect(requestTo(containsString("end_id=0"))).andRespond(page(100, 20));
        server.expect(requestTo(containsString("end_id=81"))).andRespond(page(80, 5));

        List<GachaRecord> out = new java.util.ArrayList<>();
        HoyoGachaClient.Stop stop = client.fetchBanner(Game.STAR_RAIL, url, TestFixtures.banner(Game.STAR_RAIL, "CHARACTER_EVENT"),
                1, out, FetchProgress.Listener.NONE, record -> record.id().equals("77"));

        assertThat(stop).isEqualTo(HoyoGachaClient.Stop.SAVED);
        assertThat(out).hasSize(25);
        server.verify();
    }

    @Test
    void keepsPagingWhenTheServerSendsSmallerPages() {
        // 20개를 달라고 해도 5개씩만 주는 서버: 짧은 페이지에서 멈추면 배너마다 5개만 남는다 (젠레스에서 실제로 있었던 일)
        server.expect(requestTo(containsString("end_id=0"))).andRespond(page(100, 5));
        server.expect(requestTo(containsString("end_id=96"))).andRespond(page(95, 5));
        server.expect(requestTo(containsString("end_id=91"))).andRespond(page(90, 2));
        server.expect(requestTo(containsString("end_id=89"))).andRespond(page(0, 0));

        List<GachaRecord> out = new java.util.ArrayList<>();
        HoyoGachaClient.Stop stop = client.fetchBanner(Game.STAR_RAIL, url, TestFixtures.banner(Game.STAR_RAIL, "CHARACTER_EVENT"),
                1, out, FetchProgress.Listener.NONE, HoyoGachaClient.SavedRecords.NONE);

        assertThat(stop).isEqualTo(HoyoGachaClient.Stop.END);
        assertThat(out).hasSize(12).extracting(GachaRecord::id).doesNotHaveDuplicates();
        server.verify();
    }

    @Test
    void endsWhenOnlyTheEndIdRecordComesBack() {
        // end_id 기록까지 포함해서 주는 서버: 마지막에는 빈 페이지 대신 그 기록 하나만 온다. 덜 받은 것이 아니라 끝이다
        server.expect(requestTo(containsString("end_id=0"))).andRespond(page(100, 20));
        server.expect(requestTo(containsString("end_id=81"))).andRespond(page(81, 20));
        server.expect(requestTo(containsString("end_id=62"))).andRespond(page(62, 1));

        List<GachaRecord> out = new java.util.ArrayList<>();
        HoyoGachaClient.Stop stop = client.fetchBanner(Game.STAR_RAIL, url, TestFixtures.banner(Game.STAR_RAIL, "CHARACTER_EVENT"),
                1, out, FetchProgress.Listener.NONE, HoyoGachaClient.SavedRecords.NONE);

        assertThat(stop).isEqualTo(HoyoGachaClient.Stop.END);
        assertThat(out).hasSize(39).extracting(GachaRecord::id).doesNotHaveDuplicates();
        server.verify();
    }

    @Test
    void reportsWhetherAnyBannerStoppedAtSavedRecords() {
        // 첫 배너만 저장된 기록(95번)에 닿고, 나머지 배너는 처음 보는 기록이라 끝까지 읽는다
        server.expect(requestTo(containsString("end_id=0"))).andRespond(page(100, 20));
        int others = Game.STAR_RAIL.banners().size() - 1;
        for (int i = 1; i <= others; i++) {
            server.expect(requestTo(containsString("end_id=0"))).andRespond(page(100 + i * 100, 3));
            server.expect(requestTo(containsString("end_id=" + (98 + i * 100)))).andRespond(page(0, 0));
        }

        FetchResult result = client.fetchAll(Game.STAR_RAIL, url, FetchProgress.Listener.NONE, record -> record.id().equals("95"));

        assertThat(result.reachedSaved()).isTrue();
        assertThat(result.truncated()).isFalse();
        assertThat(result.records()).hasSize(20 + 3 * others);
        server.verify();
    }

    private List<GachaRecord> fetch(String bannerKey) {
        List<GachaRecord> out = new java.util.ArrayList<>();
        client.fetchBanner(Game.STAR_RAIL, url, TestFixtures.banner(Game.STAR_RAIL, bannerKey), 1, out, FetchProgress.Listener.NONE,
                HoyoGachaClient.SavedRecords.NONE);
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
