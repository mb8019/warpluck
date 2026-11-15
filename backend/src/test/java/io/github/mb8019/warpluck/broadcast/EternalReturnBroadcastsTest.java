package io.github.mb8019.warpluck.broadcast;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

import io.github.mb8019.warpluck.eternalreturn.EternalReturnNotices;
import tools.jackson.databind.json.JsonMapper;

class EternalReturnBroadcastsTest {

    @Test
    void readsOnlyBroadcastNoticesWithTheirTime() throws IOException {
        var events = JsonMapper.shared().readTree(Files.readString(Path.of("src/test/resources/eternalreturn/events-ko.json"), StandardCharsets.UTF_8));
        // 실제 공지 18편: 방송 안내 하나만 (쿠폰 안내, 설문, 스트리머 24시간 방송 예고는 뺀다)
        List<Broadcast> broadcasts = EternalReturnBroadcasts.parse(EternalReturnNotices.parse(events, 1049590));
        assertThat(broadcasts).singleElement().satisfies(broadcast -> {
            assertThat(broadcast.id()).isEqualTo("eternalreturn-680765564125186489");
            assertThat(broadcast.game()).isEqualTo("eternalreturn");
            assertThat(broadcast.title()).isEqualTo("개발팀과의 만남 for Season 13");
            // "1. 생방송 일정 / - 2026년 11월 3일 (화) 20:00 (KST)"
            assertThat(broadcast.startsAt()).isEqualTo(Instant.parse("2026-11-03T11:00:00Z"));
            // 본문의 공식 유튜브 (치지직·SOOP·씨미 링크도 있지만 유튜브를 고른다)
            assertThat(broadcast.watchUrl()).isEqualTo("https://www.youtube.com/@EternalReturnKR");
            assertThat(broadcast.noticeUrl()).isEqualTo("https://store.steampowered.com/news/app/1049590/view/680765564125186489?l=koreana");
            assertThat(broadcast.id().length()).isLessThanOrEqualTo(40);
        });
    }

    @Test
    void unknownTimeAndMissingLinkFallBack() {
        Instant posted = Instant.parse("2026-12-01T03:00:00Z");
        var notice = new EternalReturnNotices.Notice("1", "시즌 14 쇼케이스 방송 안내", posted, List.of("방송 일정과 채널은 추후 안내드립니다."), List.of(),
                EternalReturnNotices.url(1049590, "1"));
        assertThat(EternalReturnBroadcasts.parse(List.of(notice))).singleElement().satisfies(broadcast -> {
            assertThat(broadcast.title()).isEqualTo("시즌 14 쇼케이스");
            assertThat(broadcast.startsAt()).isNull();
            assertThat(broadcast.watchUrl()).isEqualTo("https://www.youtube.com/@EternalReturnKR");
        });
        assertThat(EternalReturnBroadcasts.parse(null)).isEmpty();
    }
}
