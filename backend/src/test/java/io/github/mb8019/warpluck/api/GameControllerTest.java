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
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;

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
import io.github.mb8019.warpluck.gacha.FetchResult;
import io.github.mb8019.warpluck.gacha.GachaRecord;
import io.github.mb8019.warpluck.gacha.GachaUrl;
import io.github.mb8019.warpluck.gacha.HoyoGachaClient;
import io.github.mb8019.warpluck.game.Game;

// API 키가 환경 변수에 있어도 테스트에서 실제 Claude를 부르지 않게 비운다
@SpringBootTest(properties = {"warpluck.ai.api-key=", "warpluck.enka.enabled=false"})
@AutoConfigureMockMvc
class GameControllerTest {

    private static final String URL = "https://public-operation-hkrpg-sg.hoyoverse.com/common/gacha_record/api/getGachaLog?authkey=k";

    @Autowired
    private MockMvc mockMvc;

    /** 호요버스 서버 대신 정해진 기록을 돌려준다 (URL 검사는 실제 코드 그대로) */
    @MockitoBean
    private HoyoGachaClient client;

    private void serve(List<GachaRecord> records) {
        // 다시 스텁할 때 기존 스텁이 실행되지 않도록 doAnswer/doReturn을 쓴다
        doAnswer(invocation -> GachaUrl.parse(invocation.getArgument(1), invocation.getArgument(0),
                List.of("hoyoverse.com", "mihoyo.com"))).when(client).parseUrl(any(), anyString());
        doReturn(new FetchResult(records, false)).when(client).fetchAll(eq(Game.STAR_RAIL), any(), any());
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
        MvcResult started = mockMvc.perform(post("/api/games/starrail/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"" + URL + "\",\"fullHistory\":true}"))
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

        // 저장된 계정은 다시 불러오면 새 기록만 추가되고, 저장된 전체 기록으로 분석한다
        serve(history(160).subList(40, 160));
        String second = startAnalysis();
        mockMvc.perform(get("/api/jobs/" + second))
                .andExpect(jsonPath("$.saved.addedRecords").value(40))
                .andExpect(jsonPath("$.saved.storedRecords").value(160))
                .andExpect(jsonPath("$.report.recordCount").value(160));

        mockMvc.perform(delete("/api/jobs/" + second + "/saved"))
                .andExpect(jsonPath("$.saved").value(nullValue()));
        mockMvc.perform(get("/api/games/starrail/players/812345678")).andExpect(status().isNotFound());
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
                .andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[0].slug").value("genshin"))
                .andExpect(jsonPath("$[2].topRarityLabel").value("S급"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"genshin", "starrail", "zzz"})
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
}
