package io.github.mb8019.warpluck.api;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import io.github.mb8019.warpluck.game.Game;
import io.github.mb8019.warpluck.store.GachaRecordStore;

/**
 * 운 비교 목록은 UID의 가운데 몇 자리만 가린다. 가린 UID에 맞는 번호를 하나씩 넣어 보며 UID 전체를 알아내지 못하게,
 * 저장된 기록이 없는 UID를 묻는 횟수와 목록·비교 요청 수를 막는지
 */
@SpringBootTest(properties = {"warpluck.ai.api-key=", "warpluck.limbus.enabled=false", "warpluck.enka.enabled=false", "warpluck.codes.enabled=false",
        "warpluck.uid-misses-per-hour=3"})
@AutoConfigureMockMvc
class UidLookupLimitTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private GachaRecordStore store;

    @Test
    void lookupsOfUidsWithoutSavedRecordsRunOutButSavedAccountsStayReachable() throws Exception {
        String saved = "810000201";
        store.save(Game.STAR_RAIL, saved, List.of(), true);
        try {
            for (int i = 0; i < 3; i++) {
                mockMvc.perform(get("/api/games/starrail/players/81000030" + i)).andExpect(status().isNotFound());
            }
            // 네 번째부터는 저장된 것이 있는지 없는지도 알려 주지 않는다
            mockMvc.perform(get("/api/games/starrail/players/810000303"))
                    .andExpect(status().isTooManyRequests())
                    .andExpect(jsonPath("$.detail", containsString("저장된 기록이 없는 UID를 너무 많이 조회")));
            mockMvc.perform(get("/api/games/genshin/players/810000304")).andExpect(status().isTooManyRequests());
            // 저장된 계정은 계속 볼 수 있다
            mockMvc.perform(get("/api/games/starrail/players/" + saved))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.recordCount").value(0));
        } finally {
            store.delete(Game.STAR_RAIL, saved);
        }
    }

    @Test
    void compareCountsEveryAccountAskedForAndTheListHasItsOwnLimit() throws Exception {
        String eight = "{\"keys\":[" + java.util.stream.IntStream.range(0, 8)
                .mapToObj(i -> "\"BBBBBBBBBBBBBBBBBBBBB" + i + "\"").collect(java.util.stream.Collectors.joining(",")) + "]}";
        // 1분에 60계정까지: 여덟 계정씩이면 일곱 번
        for (int i = 0; i < 7; i++) {
            mockMvc.perform(post("/api/games/zzz/compare").contentType(MediaType.APPLICATION_JSON).content(eight)).andExpect(status().isOk());
        }
        mockMvc.perform(post("/api/games/zzz/compare").contentType(MediaType.APPLICATION_JSON).content(eight))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.detail", containsString("비교를 너무 많이")));
        for (int i = 0; i < 60; i++) {
            mockMvc.perform(get("/api/games/zzz/players")).andExpect(status().isOk());
        }
        mockMvc.perform(get("/api/games/zzz/players"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.detail", containsString("조회가 너무 많아요")));
    }
}
