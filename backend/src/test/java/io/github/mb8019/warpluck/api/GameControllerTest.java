package io.github.mb8019.warpluck.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.multipart.MultipartException;

import com.jayway.jsonpath.JsonPath;

import io.github.mb8019.warpluck.TestFixtures;
import io.github.mb8019.warpluck.analysis.AnalysisService;
import io.github.mb8019.warpluck.analysis.LuckSummary;
import io.github.mb8019.warpluck.gacha.FetchResult;
import io.github.mb8019.warpluck.gacha.GachaRecord;
import io.github.mb8019.warpluck.gacha.GachaUrl;
import io.github.mb8019.warpluck.gacha.HoyoGachaClient;
import io.github.mb8019.warpluck.gacha.KuroGachaClient;
import io.github.mb8019.warpluck.gacha.KuroLink;
import io.github.mb8019.warpluck.game.BannerType;
import io.github.mb8019.warpluck.game.Game;
import tools.jackson.databind.ObjectMapper;

// API 키가 환경 변수에 있어도 테스트에서 실제 Claude를 부르지 않게 비운다.
// 한 테스트에서 같은 계정을 여러 번 불러오므로 IP당 불러오기 제한은 넉넉히 둔다
@SpringBootTest(properties = {"warpluck.ai.api-key=", "warpluck.limbus.enabled=false", "warpluck.enka.enabled=false", "warpluck.hoyo.requests-per-minute=100",
        "warpluck.ai.requests-per-minute=100", "warpluck.codes.enabled=false", "warpluck.uid-misses-per-hour=1000"})
@AutoConfigureMockMvc
class GameControllerTest {

    private static final String URL = "https://public-operation-hkrpg-sg.hoyoverse.com/common/gacha_record/api/getGachaLog?authkey=k";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AnalysisService analysisService;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private org.springframework.jdbc.core.simple.JdbcClient jdbc;

    /** 호요버스 서버 대신 정해진 기록을 돌려준다 (URL 검사는 실제 코드 그대로) */
    @MockitoBean
    private HoyoGachaClient client;

    /** 명조 서버 대신 정해진 기록을 돌려준다 (링크 검사는 실제 코드 그대로) */
    @MockitoBean
    private KuroGachaClient kuro;

    private static final String WUWA_LINK = "https://aki-gm-resources-oversea.aki-game.net/aki/gacha/index.html#/record"
            + "?svr_id=591d6af3&player_id=500123456&lang=ko&svr_area=global&record_id=6f1a2b3c&resources_id=917dfa69";

    private void serveWuwa(List<GachaRecord> records) {
        doAnswer(invocation -> KuroLink.parse(invocation.getArgument(0))).when(kuro).parseUrl(anyString());
        doAnswer(invocation -> new FetchResult(records, false, false)).when(kuro).fetchAll(eq(Game.WUTHERING_WAVES), any(), any());
    }

    /** 명조 기록: id는 시각(초) × 10000 + 배너 종류 × 100 + 같은 초 안의 순서, 40회마다 5성 */
    private static List<GachaRecord> wuwaHistory(int pulls) {
        List<GachaRecord> records = new ArrayList<>();
        long start = 1_790_000_000L;
        for (int i = 1; i <= pulls; i++) {
            boolean fiveStar = i % 40 == 0;
            long second = start + (i - 1) / 10 * 60;
            records.add(new GachaRecord(Long.toString(second * 10_000 + 100 + (i - 1) % 10), "500123456", "1", "",
                    fiveStar ? "1404" : "21010013", fiveStar ? "기염" : "흑야의 대검 · 현명", fiveStar ? "공명자" : "무기",
                    fiveStar ? 5 : 3, "2026-09-21 12:00:00"));
        }
        return records;
    }

    private String startWuwaAnalysis(String link) throws Exception {
        MvcResult started = mockMvc.perform(post("/api/games/wuwa/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"" + link + "\",\"fullHistory\":false}"))
                .andExpect(status().isAccepted())
                .andReturn();
        String id = JsonPath.read(started.getResponse().getContentAsString(), "$.id");
        for (int i = 0; i < 100; i++) {
            String body = mockMvc.perform(get("/api/jobs/" + id)).andReturn().getResponse().getContentAsString();
            if (!"RUNNING".equals(JsonPath.read(body, "$.status"))) {
                return id;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("job did not finish");
    }

    @Test
    void wuwaLinkIsAnalyzedSavedAndMergedByUid() throws Exception {
        serveWuwa(wuwaHistory(100));
        String first = startWuwaAnalysis(WUWA_LINK);
        mockMvc.perform(get("/api/jobs/" + first))
                .andExpect(jsonPath("$.status").value("DONE"))
                .andExpect(jsonPath("$.report.game").value("wuwa"))
                .andExpect(jsonPath("$.report.recordCount").value(100))
                .andExpect(jsonPath("$.report.pools[0].banner").value("CHARACTER_EVENT"))
                .andExpect(jsonPath("$.report.pools[0].hardPity").value(80))
                .andExpect(jsonPath("$.savable").value(true));
        mockMvc.perform(post("/api/jobs/" + first + "/save"))
                .andExpect(jsonPath("$.saved.storedRecords").value(100));

        // 다시 불러오면 겹치는 100건은 그대로 두고 새 30건만 더한다 (같은 기록은 같은 id)
        serveWuwa(wuwaHistory(130));
        String second = startWuwaAnalysis(WUWA_LINK);
        mockMvc.perform(get("/api/jobs/" + second))
                .andExpect(jsonPath("$.status").value("DONE"))
                .andExpect(jsonPath("$.saved.storedRecords").value(130))
                .andExpect(jsonPath("$.saved.addedRecords").value(30))
                .andExpect(jsonPath("$.report.recordCount").value(130));
        mockMvc.perform(get("/api/games/wuwa/players/500123456"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profile").value(nullValue()))
                .andExpect(jsonPath("$.report.recordCount").value(130));
        mockMvc.perform(delete("/api/jobs/" + second + "/saved")).andExpect(status().isOk());
    }

    @Test
    void wuwaExplainsLinksFromOtherGames() throws Exception {
        serve(history(1));
        serveWuwa(List.of());
        mockMvc.perform(post("/api/games/wuwa/analyze").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"https://public-operation-hkrpg-sg.hoyoverse.com/common/gacha_record/api/getGachaLog?authkey=k&game_biz=hkrpg_global\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("붕괴: 스타레일 기록 URL이에요. 위에서 붕괴: 스타레일을 고른 뒤 다시 불러와 주세요."));
        mockMvc.perform(post("/api/games/starrail/analyze").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"" + WUWA_LINK + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("명조 기록 URL이에요. 위에서 명조를 고른 뒤 다시 불러와 주세요."));
    }

    @Test
    void wuwaFilesCannotBeImportedYet() throws Exception {
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart("/api/games/wuwa/import")
                        .file(new org.springframework.mock.web.MockMultipartFile("file", "wuwa.json", "application/json", "{}".getBytes())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("튜닝 기록 링크")));
    }

    /** 받은 페이지 수 (저장한 계정은 새 기록이 든 페이지까지만 받는지 본다) */
    private final AtomicInteger pagesRead = new AtomicInteger();

    /** 실제 클라이언트처럼 최신 기록부터 20건씩 읽고, 저장한 기록에 닿은 페이지에서 멈춘다 */
    private void serve(List<GachaRecord> records) {
        // 다시 스텁할 때 기존 스텁이 실행되지 않도록 doAnswer를 쓴다
        doAnswer(invocation -> GachaUrl.parse(invocation.getArgument(1), invocation.getArgument(0),
                List.of("hoyoverse.com", "mihoyo.com"))).when(client).parseUrl(any(), anyString());
        pagesRead.set(0);
        doAnswer(invocation -> {
            HoyoGachaClient.SavedRecords saved = invocation.getArgument(3);
            List<GachaRecord> newestFirst = new ArrayList<>(records);
            Collections.reverse(newestFirst);
            List<GachaRecord> out = new ArrayList<>();
            for (int from = 0; from < newestFirst.size(); from += 20) {
                List<GachaRecord> page = newestFirst.subList(from, Math.min(from + 20, newestFirst.size()));
                pagesRead.incrementAndGet();
                out.addAll(page);
                if (page.size() == 20 && page.stream().anyMatch(saved::contains)) {
                    return new FetchResult(out, false, true);
                }
            }
            return new FetchResult(out, false, false);
        }).when(client).fetchAll(eq(Game.STAR_RAIL), any(), any(), any());
    }

    private static List<GachaRecord> history(int pulls) {
        List<GachaRecord> records = new ArrayList<>();
        for (int i = 1; i <= pulls; i++) {
            boolean fiveStar = i % 40 == 0;
            records.add(TestFixtures.pull(i, "11", fiveStar ? TestFixtures.FEATURED_CHARACTER : "20000", fiveStar ? 5 : 3));
        }
        return records;
    }

    private String startAnalysis() throws Exception {
        return startAnalysis("starrail", URL);
    }

    private String startAnalysis(String game, String url) throws Exception {
        MvcResult started = mockMvc.perform(post("/api/games/" + game + "/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"" + url + "\",\"fullHistory\":true}"))
                .andExpect(status().isAccepted())
                .andReturn();
        String id = JsonPath.read(started.getResponse().getContentAsString(), "$.id");
        for (int i = 0; i < 100; i++) {
            String body = mockMvc.perform(get("/api/jobs/" + id)).andReturn().getResponse().getContentAsString();
            if (!"RUNNING".equals(JsonPath.read(body, "$.status"))) {
                return id;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("job did not finish");
    }

    @Test
    void savesByUidAndKeepsAddingNewRecords() throws Exception {
        serve(history(120));
        String first = startAnalysis();
        mockMvc.perform(get("/api/jobs/" + first))
                .andExpect(jsonPath("$.status").value("DONE"))
                .andExpect(jsonPath("$.report.recordCount").value(120))
                .andExpect(jsonPath("$.savable").value(true))
                .andExpect(jsonPath("$.saved").value(nullValue()));
        mockMvc.perform(get("/api/games/starrail/players/812345678"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail", containsString("UID로 저장")));

        mockMvc.perform(post("/api/jobs/" + first + "/save"))
                .andExpect(jsonPath("$.saved.storedRecords").value(120))
                .andExpect(jsonPath("$.saved.addedRecords").value(120));
        mockMvc.perform(get("/api/games/starrail/players/812345678"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recordCount").value(120))
                .andExpect(jsonPath("$.report.overall.fiveStarCount").value(3))
                // UID로 볼 때도 워프 기록 목록이 저장된 기록에서 나온다
                .andExpect(jsonPath("$.report.pools[0].history", hasSize(3)))
                .andExpect(jsonPath("$.report.pools[0].history[0].pity").value(40))
                .andExpect(jsonPath("$.report.pools[0].history[0].itemId").value(TestFixtures.FEATURED_CHARACTER))
                .andExpect(jsonPath("$.report.pools[0].history[0].time").value("2026-05-01 12:00:00"))
                .andExpect(jsonPath("$.report.pools[0].history[0].pityExact").value(true));

        // 저장된 계정은 다시 불러오면 새 기록만 추가되고, 저장된 전체 기록으로 분석한다.
        // 새 기록 40건과 저장된 기록이 처음 겹치는 페이지까지(3페이지)만 받는다 (게임 서버에는 6페이지가 있다)
        serve(history(160).subList(40, 160));
        String second = startAnalysis();
        assertThat(pagesRead.get()).isEqualTo(3);
        mockMvc.perform(get("/api/jobs/" + second))
                .andExpect(jsonPath("$.saved.addedRecords").value(40))
                .andExpect(jsonPath("$.saved.storedRecords").value(160))
                .andExpect(jsonPath("$.report.recordCount").value(160))
                .andExpect(jsonPath("$.report.overall.fiveStarCount").value(4))
                .andExpect(jsonPath("$.report.pools[0].history[0].pityExact").value(true));
        mockMvc.perform(get("/api/games/starrail/players/812345678"))
                .andExpect(jsonPath("$.recordCount").value(160))
                .andExpect(jsonPath("$.report.fullHistory").value(true));

        mockMvc.perform(delete("/api/jobs/" + second + "/saved"))
                .andExpect(jsonPath("$.saved").value(nullValue()));
        mockMvc.perform(get("/api/games/starrail/players/812345678")).andExpect(status().isNotFound());
        // 새 기록만 받은 작업은 지운 뒤에 다시 저장하면 오래된 기록이 빠지므로 거절한다
        mockMvc.perform(post("/api/jobs/" + second + "/save"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("다시 불러온 뒤")));
        mockMvc.perform(get("/api/games/starrail/players/812345678")).andExpect(status().isNotFound());

        // 저장 기록이 없으면 처음부터 끝까지 받는다
        serve(history(160).subList(40, 160));
        String third = startAnalysis();
        assertThat(pagesRead.get()).isEqualTo(6);
        mockMvc.perform(post("/api/jobs/" + third + "/save"))
                .andExpect(jsonPath("$.saved.storedRecords").value(120));
        mockMvc.perform(delete("/api/jobs/" + third + "/saved"));
    }

    @Test
    void savedAccountsAreOnTheCompareListWithAMaskedUidAndTheOwnerCanTakeThemOff() throws Exception {
        serve(history(120));
        String job = startAnalysis();
        // 본문 없이 저장해도(여러 게임을 한꺼번에 저장할 때, 예전 화면) 목록에 올라간다. 메모만 없다
        mockMvc.perform(post("/api/jobs/" + job + "/save"))
                .andExpect(jsonPath("$.saved.listed").value(true))
                .andExpect(jsonPath("$.saved.memo").value(nullValue()));
        String firstList = mockMvc.perform(get("/api/games/starrail/players"))
                .andExpect(jsonPath("$.players[?(@.uid == '81****678')]", hasSize(1)))
                .andExpect(jsonPath("$.players[?(@.uid == '81****678' && @.memo == null)]", hasSize(1)))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        // 목록에는 마지막으로 저장한 때와 처음 저장한(등록한) 때가 같이 나간다. 방금 저장했으니 둘이 거의 같다
        String savedAt = ((List<String>) JsonPath.read(firstList, "$.players[?(@.uid == '81****678')].updatedAt")).getFirst();
        String registeredAt = ((List<String>) JsonPath.read(firstList, "$.players[?(@.uid == '81****678')].createdAt")).getFirst();
        assertThat(java.time.Instant.parse(registeredAt)).isBeforeOrEqualTo(java.time.Instant.parse(savedAt))
                .isBetween(java.time.Instant.now().minusSeconds(60), java.time.Instant.now().plusSeconds(1));

        // 메모와 함께 저장: 줄바꿈과 이어진 공백은 다듬는다
        mockMvc.perform(post("/api/jobs/" + job + "/save").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"listed\":true,\"memo\":\"  민수\\n본계  \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.saved.listed").value(true))
                .andExpect(jsonPath("$.saved.memo").value("민수 본계"));
        String list = mockMvc.perform(get("/api/games/starrail/players"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.players[?(@.uid == '81****678')].memo").value("민수 본계"))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        // 목록에는 UID 전체가 나가지 않는다
        assertThat(list).doesNotContain("812345678");
        String key = ((List<String>) JsonPath.read(list, "$.players[?(@.uid == '81****678')].key")).getFirst();
        assertThat(key).matches("[A-Za-z0-9_-]{22}");
        // 다른 게임의 목록에는 없다
        mockMvc.perform(get("/api/games/genshin/players")).andExpect(jsonPath("$.players[?(@.uid == '81****678')]", hasSize(0)));

        // 다시 불러오면(이미 저장된 계정) 새 기록이 더해질 뿐이다: 목록에는 여전히 한 줄이고, 이름과 메모도 그대로다
        serve(history(160).subList(40, 160));
        String again = startAnalysis();
        mockMvc.perform(get("/api/jobs/" + again))
                .andExpect(jsonPath("$.saved.storedRecords").value(160))
                .andExpect(jsonPath("$.saved.listed").value(true))
                .andExpect(jsonPath("$.saved.memo").value("민수 본계"));
        mockMvc.perform(get("/api/games/starrail/players"))
                .andExpect(jsonPath("$.players[?(@.uid == '81****678')]", hasSize(1)))
                .andExpect(jsonPath("$.players[?(@.uid == '81****678')].key").value(key));
        // 본문 없이 다시 저장해도 그대로 둔다
        mockMvc.perform(post("/api/jobs/" + again + "/save"))
                .andExpect(jsonPath("$.saved.listed").value(true))
                .andExpect(jsonPath("$.saved.memo").value("민수 본계"));

        // 메모 고치기, 너무 긴 메모는 거절
        mockMvc.perform(put("/api/jobs/" + again + "/listing").contentType(MediaType.APPLICATION_JSON).content("{\"listed\":true,\"memo\":\"부계\"}"))
                .andExpect(jsonPath("$.saved.memo").value("부계"));
        mockMvc.perform(put("/api/jobs/" + again + "/listing").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"listed\":true,\"memo\":\"" + "가".repeat(31) + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("30자까지")));
        mockMvc.perform(get("/api/games/starrail/players")).andExpect(jsonPath("$.players[?(@.uid == '81****678')].memo").value("부계"));

        // 목록에서 고른 계정의 비교: UID는 가려서, 메모와 함께
        String compared = mockMvc.perform(post("/api/games/starrail/compare").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"keys\":[\"" + key + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.players", hasSize(1)))
                .andExpect(jsonPath("$.players[0].uid").value("81****678"))
                .andExpect(jsonPath("$.players[0].memo").value("부계"))
                .andExpect(jsonPath("$.players[0].key").value(key))
                .andExpect(jsonPath("$.players[0].recordCount").value(160))
                .andExpect(jsonPath("$.players[0].overall.fiveStarCount").value(4))
                .andExpect(jsonPath("$.players[0].pools[0].banner").value("CHARACTER_EVENT"))
                .andExpect(jsonPath("$.players[0].pools[0].totalPulls").value(160))
                .andExpect(jsonPath("$.players[0].pools[0].topCount").value(4))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(compared).doesNotContain("812345678");

        // 같은 계정을 두 번 넣어도 한 번만, 모르는 이름(모양은 맞는)은 말없이 뺀다
        mockMvc.perform(post("/api/games/starrail/compare").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"keys\":[\"" + key + "\",\"" + key + "\",\"AAAAAAAAAAAAAAAAAAAAAA\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.players", hasSize(1)))
                .andExpect(jsonPath("$.players[0].key").value(key));
        // 이름 모양이 아닌 것(UID, 짧은 글, 제어 문자·한글·이모지)은 DB까지 가지 않고 거절한다. UID로는 비교를 청할 수 없다
        for (String odd : List.of("812345678", "no-such-name", "키키키키키키키키키키키키키키키키키키키키키키", "\\u0000AAAAAAAAAAAAAAAAAAAAA",
                "\\u202eAAAAAAAAAAAAAAAAAAAAA", "AAAAAAAAAAAAAAAAAAAAA😀", "' or 1=1 -- AAAAAAAAAAA")) {
            mockMvc.perform(post("/api/games/starrail/compare").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"keys\":[\"" + key + "\",\"" + odd + "\"]}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail", containsString("올바르지 않아요")));
        }
        mockMvc.perform(post("/api/games/starrail/compare").contentType(MediaType.APPLICATION_JSON).content("{\"keys\":[null]}"))
                .andExpect(status().isBadRequest());
        // 다른 게임에서는 그 이름이 통하지 않는다
        mockMvc.perform(post("/api/games/genshin/compare").contentType(MediaType.APPLICATION_JSON).content("{\"keys\":[\"" + key + "\"]}"))
                .andExpect(jsonPath("$.players", hasSize(0)));

        // 잘못된 요청
        mockMvc.perform(post("/api/games/starrail/compare").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("골라 주세요")));
        mockMvc.perform(post("/api/games/starrail/compare").contentType(MediaType.APPLICATION_JSON).content("{\"keys\":[]}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/games/starrail/compare").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"keys\":[" + java.util.stream.IntStream.range(0, 9)
                                .mapToObj(i -> "\"AAAAAAAAAAAAAAAAAAAAA" + i + "\"").collect(java.util.stream.Collectors.joining(",")) + "]}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/games/honkai3/compare").contentType(MediaType.APPLICATION_JSON).content("{\"keys\":[\"" + key + "\"]}"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/games/honkai3/players")).andExpect(status().isNotFound());

        // 목록에서 내리면 목록과 비교에서 빠진다 (UID를 아는 사람은 UID로 보기에서 여전히 볼 수 있다)
        mockMvc.perform(put("/api/jobs/" + again + "/listing").contentType(MediaType.APPLICATION_JSON).content("{\"listed\":false}"))
                .andExpect(jsonPath("$.saved.listed").value(false));
        mockMvc.perform(get("/api/games/starrail/players")).andExpect(jsonPath("$.players[?(@.uid == '81****678')]", hasSize(0)));
        mockMvc.perform(post("/api/games/starrail/compare").contentType(MediaType.APPLICATION_JSON).content("{\"keys\":[\"" + key + "\"]}"))
                .andExpect(jsonPath("$.players", hasSize(0)));
        mockMvc.perform(get("/api/games/starrail/players/812345678")).andExpect(status().isOk());

        // 저장을 지운 뒤에는 올릴 수 없다
        mockMvc.perform(delete("/api/jobs/" + again + "/saved")).andExpect(status().isOk());
        mockMvc.perform(put("/api/jobs/" + again + "/listing").contentType(MediaType.APPLICATION_JSON).content("{\"listed\":true}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("먼저 UID로 저장")));
        mockMvc.perform(put("/api/jobs/no-such-job/listing").contentType(MediaType.APPLICATION_JSON).content("{\"listed\":true}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void linksAccountsLoadedTogetherSoOneUidShowsTheOthers() throws Exception {
        serve(history(40));
        List<GachaRecord> genshinRecords = new ArrayList<>();
        for (int i = 1; i <= 30; i++) {
            genshinRecords.add(TestFixtures.pull(i, "301", "10000", 3));
        }
        doAnswer(invocation -> new FetchResult(genshinRecords, false, false)).when(client).fetchAll(eq(Game.GENSHIN), any(), any(), any());
        String starrail = startAnalysis();
        String genshin = startAnalysis("genshin", "https://public-operation-hk4e-sg.hoyoverse.com/gacha_info/api/getGachaLog?authkey=k&game_biz=hk4e_global");

        // 저장하기 전에는 이을 수 없다
        mockMvc.perform(post("/api/jobs/link").contentType(MediaType.APPLICATION_JSON).content(linkBody(starrail, genshin)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("저장한 계정만")));
        mockMvc.perform(post("/api/jobs/" + starrail + "/save")).andExpect(status().isOk());
        mockMvc.perform(post("/api/jobs/" + genshin + "/save")).andExpect(status().isOk());

        // 게임이 하나뿐이거나 같은 작업을 두 번 넣거나 모르는 작업이면 거절한다 (남의 UID는 작업 id를 몰라서 엮을 수 없다)
        mockMvc.perform(post("/api/jobs/link").contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[\"" + starrail + "\"]}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/jobs/link").contentType(MediaType.APPLICATION_JSON).content(linkBody(starrail, starrail)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("두 개 이상")));
        mockMvc.perform(post("/api/jobs/link").contentType(MediaType.APPLICATION_JSON).content(linkBody(starrail, "no-such-job")))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/games/starrail/players/812345678")).andExpect(jsonPath("$.linked", hasSize(0)));

        mockMvc.perform(post("/api/jobs/link").contentType(MediaType.APPLICATION_JSON).content(linkBody(starrail, genshin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].linked[0].game").value("genshin"))
                .andExpect(jsonPath("$[1].linked[0].game").value("starrail"));
        // UID 하나로 보면 이어진 다른 게임 계정이 함께 나온다 (화면이 그 계정도 불러온다)
        mockMvc.perform(get("/api/games/starrail/players/812345678"))
                .andExpect(jsonPath("$.linked", hasSize(1)))
                .andExpect(jsonPath("$.linked[0].game").value("genshin"))
                .andExpect(jsonPath("$.linked[0].uid").value("812345678"));
        mockMvc.perform(get("/api/jobs/" + starrail)).andExpect(jsonPath("$.linked[0].game").value("genshin"));

        // 연결을 풀면 둘 다 혼자가 된다. 저장한 기록은 그대로다
        mockMvc.perform(delete("/api/jobs/" + starrail + "/link")).andExpect(jsonPath("$.linked", hasSize(0)));
        mockMvc.perform(get("/api/games/genshin/players/812345678"))
                .andExpect(jsonPath("$.linked", hasSize(0)))
                .andExpect(jsonPath("$.recordCount").value(30));
        mockMvc.perform(delete("/api/jobs/" + starrail + "/saved"));
        mockMvc.perform(delete("/api/jobs/" + genshin + "/saved"));
    }

    private static String linkBody(String... ids) {
        return "{\"ids\":[\"" + String.join("\",\"", ids) + "\"]}";
    }

    @Test
    void refetchesEverythingOnceWhenSavedRecordsMayHaveAGap() throws Exception {
        // 젠레스가 배너마다 첫 몇 개만 받던 때처럼, 최신 5개만 저장된 계정 (게임 서버에는 120개가 있다)
        serve(history(120).subList(115, 120));
        mockMvc.perform(post("/api/jobs/" + startAnalysis() + "/save")).andExpect(jsonPath("$.saved.storedRecords").value(5));

        // 그대로 다시 불러오면 저장된 기록이 든 첫 페이지에서 멈춰서 빈 곳(1~100)이 채워지지 않는다
        serve(history(120));
        startAnalysis();
        assertThat(pagesRead.get()).isEqualTo(1);
        mockMvc.perform(get("/api/games/starrail/players/812345678")).andExpect(jsonPath("$.recordCount").value(20));

        // 다시 받기 표시(V4 마이그레이션이 젠레스 계정에 단다)가 있으면 저장된 기록에서 멈추지 않고 끝까지 받는다
        jdbc.sql("update player set refetch_full = true where game = 'starrail' and uid = '812345678'").update();
        serve(history(120));
        startAnalysis();
        assertThat(pagesRead.get()).isEqualTo(6);
        mockMvc.perform(get("/api/games/starrail/players/812345678")).andExpect(jsonPath("$.recordCount").value(120));

        // 끝까지 받아 합쳤으니 표시는 지워지고, 다음부터는 다시 새 기록이 든 페이지까지만 받는다
        serve(history(130));
        String last = startAnalysis();
        assertThat(pagesRead.get()).isEqualTo(1);
        mockMvc.perform(get("/api/games/starrail/players/812345678")).andExpect(jsonPath("$.recordCount").value(130));
        mockMvc.perform(delete("/api/jobs/" + last + "/saved"));
    }

    @Test
    void keepsTheRefetchMarkUntilAFetchReallyReachesTheEnd() throws Exception {
        serve(history(120).subList(115, 120));
        mockMvc.perform(post("/api/jobs/" + startAnalysis() + "/save")).andExpect(jsonPath("$.saved.storedRecords").value(5));
        jdbc.sql("update player set refetch_full = true where game = 'starrail' and uid = '812345678'").update();

        // 페이지가 넘어가지 않아 첫 페이지만 받고 멈췄다(끝까지 못 받음): 빈 곳이 그대로일 수 있으니 표시를 남긴다
        doAnswer(invocation -> {
            List<GachaRecord> newestFirst = new ArrayList<>(history(120));
            Collections.reverse(newestFirst);
            return new FetchResult(new ArrayList<>(newestFirst.subList(0, 20)), true, false);
        }).when(client).fetchAll(eq(Game.STAR_RAIL), any(), any(), any());
        startAnalysis();
        assertThat(refetchMark()).isTrue();
        mockMvc.perform(get("/api/games/starrail/players/812345678")).andExpect(jsonPath("$.recordCount").value(20));

        // 끝까지 받으면 그때 지운다
        serve(history(120));
        String last = startAnalysis();
        assertThat(pagesRead.get()).isEqualTo(6);
        assertThat(refetchMark()).isFalse();
        mockMvc.perform(get("/api/games/starrail/players/812345678")).andExpect(jsonPath("$.recordCount").value(120));
        mockMvc.perform(delete("/api/jobs/" + last + "/saved"));
    }

    private boolean refetchMark() {
        return jdbc.sql("select refetch_full from player where game = 'starrail' and uid = '812345678'").query(Boolean.class).single();
    }

    @Test
    void readsEverythingWhenFirstPullCheckIsNew() throws Exception {
        // "첫 뽑기부터 있음" 없이 저장한 계정을 체크하고 다시 불러오면, 가장 오래된 기록까지 받아야 확인할 수 있다
        serve(history(120));
        MvcResult started = mockMvc.perform(post("/api/games/starrail/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"" + URL + "\",\"fullHistory\":false}"))
                .andExpect(status().isAccepted())
                .andReturn();
        String first = JsonPath.read(started.getResponse().getContentAsString(), "$.id");
        for (int i = 0; i < 100 && mockMvc.perform(get("/api/jobs/" + first)).andReturn().getResponse()
                .getContentAsString().contains("RUNNING"); i++) {
            Thread.sleep(50);
        }
        mockMvc.perform(post("/api/jobs/" + first + "/save")).andExpect(jsonPath("$.saved.storedRecords").value(120));
        mockMvc.perform(get("/api/games/starrail/players/812345678")).andExpect(jsonPath("$.report.fullHistory").value(false));

        serve(history(160));
        startAnalysis();
        assertThat(pagesRead.get()).isEqualTo(8);
        mockMvc.perform(get("/api/games/starrail/players/812345678"))
                .andExpect(jsonPath("$.recordCount").value(160))
                .andExpect(jsonPath("$.report.fullHistory").value(true));

        // 이제 "첫 뽑기부터 있음"이 저장됐으니 다음에는 새 기록이 있는 페이지까지만 받는다
        // (새 기록 10건과 저장된 기록이 첫 페이지에 같이 있다)
        serve(history(170));
        String last = startAnalysis();
        assertThat(pagesRead.get()).isEqualTo(1);
        mockMvc.perform(get("/api/games/starrail/players/812345678"))
                .andExpect(jsonPath("$.recordCount").value(170))
                .andExpect(jsonPath("$.report.fullHistory").value(true));
        mockMvc.perform(delete("/api/jobs/" + last + "/saved"));
    }

    @Test
    void unknownJobGetsKoreanMessage() throws Exception {
        mockMvc.perform(get("/api/jobs/nope"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail", containsString("30분")));
    }

    @Test
    void listsAllGames() throws Exception {
        mockMvc.perform(get("/api/games"))
                .andExpect(jsonPath("$", hasSize(4)))
                .andExpect(jsonPath("$[0].slug").value("genshin"))
                .andExpect(jsonPath("$[2].topRarityLabel").value("S급"))
                .andExpect(jsonPath("$[3].slug").value("wuwa"))
                .andExpect(jsonPath("$[3].pullTerm").value("튜닝"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"genshin", "starrail", "zzz", "wuwa"})
    void demoWorksForEveryGame(String game) throws Exception {
        mockMvc.perform(get("/api/games/" + game + "/demo").param("seed", "42"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.game").value(game))
                .andExpect(jsonPath("$.overall.topPercent", notNullValue()))
                // 반올림 전 값은 서버 안에서만 쓴다
                .andExpect(jsonPath("$.overall.rawTopPercent").doesNotExist())
                .andExpect(jsonPath("$.pools[0].luck.rawTopPercent").doesNotExist())
                .andExpect(jsonPath("$.pools[0].history[0].name", notNullValue()))
                .andExpect(jsonPath("$.pools[0].history[0].rank", notNullValue()));
    }

    @Test
    void rejectsUnknownGameAndBadUid() throws Exception {
        mockMvc.perform(get("/api/games/honkai3/demo"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("지원하지 않는 게임이에요."));
        mockMvc.perform(get("/api/games/genshin/players/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("UID는 숫자 6~12자리예요."));
    }

    @Test
    void rejectsNonHoyoverseUrlWithKoreanMessage() throws Exception {
        serve(List.of());
        mockMvc.perform(post("/api/games/starrail/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"https://example.com/getGachaLog?authkey=x\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("호요버스 뽑기 기록 URL이 아니에요."));
    }

    @Test
    void malformedBodyGetsKoreanMessage() throws Exception {
        mockMvc.perform(post("/api/games/starrail/analyze").contentType(MediaType.APPLICATION_JSON).content("not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("요청 값이 올바르지 않아요."));
    }

    @Test
    void commentFallsBackToTemplateWithoutApiKey() throws Exception {
        mockMvc.perform(post("/api/comment")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"game\":\"원신\",\"pullTerm\":\"기원\",\"topRarityLabel\":\"5성\",\"overallTopPercent\":12.3,\"pools\":[]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("template"))
                .andExpect(jsonPath("$.text", containsString("상위 12.3%")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"genshin", "starrail", "zzz"})
    void commentAcceptsSummaryOfAccountThatPulledOnEveryBanner(String slug) throws Exception {
        // 분석 결과의 요약을 그대로 돌려보내므로, 모든 배너를 뽑은 계정(젠레스는 운 계산 배너 6개)의 요약도 받아야 한다
        Game game = Game.fromSlug(slug).orElseThrow();
        List<GachaRecord> records = new ArrayList<>();
        long n = 0;
        for (BannerType banner : game.banners()) {
            for (int i = 1; i <= 20; i++) {
                records.add(TestFixtures.pull(++n, banner.queryValue(), "20000", i == 20 ? game.topRank() : game.topRank() - 2));
            }
        }
        LuckSummary summary = analysisService.analyze(game, records, true).summary();
        assertThat(summary.pools()).hasSize((int) game.banners().stream().filter(BannerType::scored).count());

        mockMvc.perform(post("/api/comment").contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(summary)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.text", notNullValue()));
    }

    @Test
    void rejectsOutOfRangeSummary() throws Exception {
        mockMvc.perform(post("/api/comment")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"game\":\"원신\",\"pullTerm\":\"기원\",\"topRarityLabel\":\"5성\",\"overallTopPercent\":250,\"pools\":[]}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void refusesFetchMixingAccountsAndDoesNotOfferSavingForOddUids() throws Exception {
        List<GachaRecord> mixed = new ArrayList<>(history(40));
        mixed.add(new GachaRecord("1800000000000000001", "899999999", "11", "2001", "20000", "아이템", "광추", 3, "2026-05-02 12:00:00"));
        serve(mixed);
        String id = startAnalysis();
        mockMvc.perform(get("/api/jobs/" + id))
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.error.detail", containsString("여러 계정")));

        List<GachaRecord> oddUid = history(40).stream()
                .map(r -> new GachaRecord(r.id(), "abc", r.gachaType(), r.gachaId(), r.itemId(), r.name(), r.itemType(), r.rank(), r.time()))
                .toList();
        serve(oddUid);
        String second = startAnalysis();
        mockMvc.perform(get("/api/jobs/" + second))
                .andExpect(jsonPath("$.status").value("DONE"))
                .andExpect(jsonPath("$.savable").value(false));
        mockMvc.perform(post("/api/jobs/" + second + "/save")).andExpect(status().isConflict());
    }

    @Test
    void frameworkErrorsAreKoreanProblemDetails() throws Exception {
        mockMvc.perform(delete("/api/games"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().exists("Allow"))
                .andExpect(jsonPath("$.detail").value("지원하지 않는 요청 방식이에요."));
        mockMvc.perform(get("/api/games/starrail/demo").param("seed", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("요청 값이 올바르지 않아요."));
        // 경계 문자열이 없는 multipart는 실제 서버(Tomcat)에서만 MultipartException이 나서 처리기를 직접 부른다
        assertThat(new ApiExceptionHandler().handleMultipart(new MultipartException("no boundary")).getDetail())
                .isEqualTo("파일을 읽지 못했어요.");
        mockMvc.perform(post("/api/games/starrail/analyze").contentType(MediaType.TEXT_PLAIN).content("x"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.detail").value("요청 형식이 올바르지 않아요."));
    }

    @Test
    void commentAcceptsLongPitiesButRejectsImpossibleFiftyFifty() throws Exception {
        String pool = "{\"banner\":\"캐릭터 이벤트 워프\",\"totalPulls\":200,\"fiveStars\":1,\"currentPity\":10,"
                + "\"averagePity\":95,\"expectedAveragePity\":62.3,\"topPercent\":99.9,"
                + "\"fiftyFifty\":{\"played\":%d,\"won\":%d,\"topPercent\":50},"
                + "\"unluckiest\":{\"name\":\"히메코\",\"pity\":95}}";
        String body = "{\"game\":\"붕괴: 스타레일\",\"pullTerm\":\"워프\",\"topRarityLabel\":\"5성\",\"overallTopPercent\":99.9,\"pools\":[%s]}";
        mockMvc.perform(post("/api/comment").contentType(MediaType.APPLICATION_JSON).content(body.formatted(pool.formatted(1, 0))))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/comment").contentType(MediaType.APPLICATION_JSON).content(body.formatted(pool.formatted(1, 5))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void redeemCodesPerGame() throws Exception {
        // 목록 받기는 꺼 두었다 (실제 커뮤니티 목록을 부르지 않게): 네 게임 모두 지원
        for (String game : List.of("genshin", "starrail", "zzz", "wuwa")) {
            mockMvc.perform(get("/api/games/" + game + "/codes"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.game").value(game))
                    .andExpect(jsonPath("$.supported").value(true))
                    .andExpect(jsonPath("$.codes", hasSize(0)))
                    .andExpect(jsonPath("$.checkedAt").value(nullValue()));
        }
        mockMvc.perform(get("/api/games/nope/codes")).andExpect(status().isNotFound());
    }
}
