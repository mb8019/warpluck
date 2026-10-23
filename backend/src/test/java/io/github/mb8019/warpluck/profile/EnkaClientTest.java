package io.github.mb8019.warpluck.profile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import io.github.mb8019.warpluck.TestFixtures;
import io.github.mb8019.warpluck.config.WarpLuckProperties;
import io.github.mb8019.warpluck.game.Game;

/** 응답 모양은 Enka 문서와 enka-py 기준 (이 환경에서는 실제 Enka에 접속할 수 없다) */
class EnkaClientTest {

    private final RestClient.Builder builder = RestClient.builder().baseUrl("https://enka.test").defaultHeader("User-Agent", "warpluck-test");
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final EnkaClient client = new EnkaClient(builder.build(), new WarpLuckProperties(
            TestFixtures.properties().standardPools(), TestFixtures.properties().hoyo(), TestFixtures.properties().kuro(),
            TestFixtures.properties().ai(),
            new WarpLuckProperties.Enka(true, "https://enka.test", Duration.ofSeconds(1))));

    @Test
    void readsNicknameAndLevelForEachGame() {
        server.expect(requestTo("https://enka.test/api/uid/812345678?info")).andExpect(header("User-Agent", "warpluck-test"))
                .andRespond(withSuccess("{\"playerInfo\":{\"nickname\":\"여행자\",\"level\":60,\"signature\":\"안녕\"},\"ttl\":60}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://enka.test/api/hsr/uid/800000001"))
                .andRespond(withSuccess("{\"detailInfo\":{\"nickname\":\"개척자\",\"level\":70}}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://enka.test/api/zzz/uid/1300000001"))
                .andRespond(withSuccess("{\"PlayerInfo\":{\"SocialDetail\":{\"Desc\":\"\",\"ProfileDetail\":{\"Nickname\":\"로프꾼\",\"Level\":55}}}}", MediaType.APPLICATION_JSON));

        assertThat(client.profile(Game.GENSHIN, "812345678")).contains(new PlayerProfile("여행자", 60, "모험 등급", "안녕"));
        assertThat(client.profile(Game.STAR_RAIL, "800000001")).contains(new PlayerProfile("개척자", 70, "개척 레벨", null));
        assertThat(client.profile(Game.ZZZ, "1300000001")).contains(new PlayerProfile("로프꾼", 55, "인터노트 레벨", null));
        server.verify();
    }

    @Test
    void missingProfileIsEmptyAndCached() {
        server.expect(requestTo("https://enka.test/api/hsr/uid/800000002")).andRespond(withResourceNotFound());

        assertThat(client.profile(Game.STAR_RAIL, "800000002")).isEmpty();
        // 두 번째는 캐시에서 (요청이 한 번만 가야 verify를 통과한다)
        assertThat(client.profile(Game.STAR_RAIL, "800000002")).isEmpty();
        server.verify();
    }
}
