package io.github.mb8019.warpluck.health;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

// 바깥에 묻는 기능은 모두 꺼 두고, 상태를 모으는 것과 답의 모양만 본다
@SpringBootTest(properties = {"warpluck.ai.api-key=", "warpluck.ggst-news.enabled=false", "warpluck.broadcasts.enabled=false",
        "warpluck.limbus.enabled=false", "warpluck.limbus-rewards.enabled=false", "warpluck.silverpalace-rewards.enabled=false", "warpluck.trickcal.enabled=false", "warpluck.lostark.enabled=false", "warpluck.enka.enabled=false", "warpluck.codes.enabled=false",
        "warpluck.bluearchive.enabled=false", "warpluck.eternalreturn.enabled=false", "warpluck.endgame.enabled=false", "warpluck.ggst.enabled=false",
        "warpluck.character-reveals.enabled=false", "warpluck.notify.youtube.enabled=false"})
@AutoConfigureMockMvc
class FeedStatusControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private FeedWatcher watcher;

    @Test
    void startsEmptyThenListsEveryFeedAfterACheck() throws Exception {
        // 서버가 막 켜졌을 때: 아직 본 적이 없다
        mockMvc.perform(get("/api/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.feeds").isArray());

        FeedStatus status = watcher.check();

        // 꺼 둔 기능은 못 받는 것으로 치지 않고, 기록도 남기지 않는다
        assertThat(status.feeds()).hasSize(23).noneMatch(FeedStatus.Feed::failing).noneMatch(FeedStatus.Feed::enabled);
        mockMvc.perform(get("/api/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.generatedAt").isString())
                .andExpect(jsonPath("$.feeds.length()").value(23))
                .andExpect(jsonPath("$.feeds[0].id").value("codes-genshin"))
                .andExpect(jsonPath("$.feeds[0].label").value("원신 리딤코드"))
                .andExpect(jsonPath("$.feeds[0].enabled").value(false))
                .andExpect(jsonPath("$.feeds[0].stale").value(false))
                .andExpect(jsonPath("$.feeds[0].checkedAt").doesNotExist())
                .andExpect(jsonPath("$.feeds[0].downSince").doesNotExist());
    }
}
