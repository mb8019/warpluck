package io.github.mb8019.warpluck.ggst;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.web.client.RestClient;

import io.github.mb8019.warpluck.config.UserFacingException;

class GgstServiceTest {

    private static final String API = "https://puddle.test/ggst/api";
    private static final Instant NOW = Instant.parse("2026-10-27T06:00:00Z");

    private MockRestServiceServer server;
    private RestClient restClient;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(API);
        // 캐릭터 상세는 동시에 받아서 요청 순서가 정해져 있지 않다
        server = MockRestServiceServer.bindTo(builder).ignoreExpectOrder(true).build();
        restClient = builder.build();
    }

    private GgstService service(boolean enabled, int detailCharacters, int upstreamPerMinute) {
        GgstProperties properties = new GgstProperties(enabled, API, Duration.ofMinutes(5), 12, 3, detailCharacters,
                upstreamPerMinute, Duration.ofSeconds(5));
        return new GgstService(new PuddleFarmClient(restClient, properties), properties, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private GgstService service() {
        return service(true, 2, 100);
    }

    private void expect(String path, String json) {
        server.expect(requestTo(API + path)).andRespond(withSuccess(json, MediaType.APPLICATION_JSON));
    }

    @Test
    void groupsSearchRowsByPlayerWithTheExactNameFirst() {
        expect("/player/search?search_string=Sol&exact=false", """
                {"results":[
                  {"id":"300","name":"SolBadguy","rating":10001650,"char_short":"SO","char_long":"Sol"},
                  {"id":"100","name":"Sol","rating":15600,"char_short":"KY","char_long":"Ky"},
                  {"id":"100","name":"Sol","rating":28400,"char_short":"MA","char_long":"May"},
                  {"id":"","name":"broken","rating":1,"char_short":"SO","char_long":"Sol"},
                  {"id":"400","name":"bad code","rating":1,"char_short":"sol","char_long":"Sol"}
                ]}""");

        GgstSearch result = service().search("Sol");

        server.verify();
        assertThat(result.query()).isEqualTo("Sol");
        assertThat(result.players()).extracting(GgstSearch.Player::id).containsExactly("100", "300");
        GgstSearch.Player exact = result.players().getFirst();
        assertThat(exact.characters()).extracting(GgstSearch.Character::code).containsExactly("MA", "KY");
        assertThat(exact.characters().getFirst().rank()).isEqualTo(new GgstRank("Platinum 3", "platinum", 28_400, "RP"));
        assertThat(result.players().get(1).characters().getFirst().rank().name()).isEqualTo("Vanquisher I Ignis");
    }

    @Test
    void encodesTheQueryAndRemembersResults() {
        expect("/player/search?search_string=a%26b%2Fc%23d%20%ED%95%9C&exact=false", "{\"results\":[]}");
        GgstService service = service();

        assertThat(service.search("a&b/c#d 한").players()).isEmpty();
        // 같은 검색어(대소문자 무시)는 다시 묻지 않는다
        assertThat(service.search("A&B/C#D 한").players()).isEmpty();
        server.verify();
    }

    @Test
    void showsAtMostTwentyPlayers() {
        StringBuilder rows = new StringBuilder();
        for (int i = 1; i <= 30; i++) {
            rows.append(i > 1 ? "," : "").append("{\"id\":\"").append(i).append("\",\"name\":\"p").append(i)
                    .append("\",\"rating\":").append(1000 * i).append(",\"char_short\":\"SO\",\"char_long\":\"Sol\"}");
        }
        expect("/player/search?search_string=p&exact=false", "{\"results\":[" + rows + "]}");

        GgstSearch result = service().search("p");

        assertThat(result.players()).hasSize(GgstService.MAX_PLAYERS);
        // 레이팅 높은 순
        assertThat(result.players().getFirst().id()).isEqualTo("30");
    }

    private static final String PLAYER = """
            {"id":"210806220014717141","name":"Daru","platform":"PC","top_global":1,
             "tags":[{"tag":"EVO Japan '25","style":"{}"}],
             "ratings":[
               {"rating":24400,"char_short":"SO","character":"Sol","match_count":10,"top_char":0,"is_legend":false},
               {"rating":10002205,"char_short":"IN","character":"I-No","match_count":4461,"top_char":1,"is_legend":true},
               {"rating":0,"char_short":"KY","character":"Ky","match_count":0,"top_char":0,"is_legend":false}
             ]}""";

    @Test
    void combinesRanksWinRatesMatchupsAndRecentMatches() {
        expect("/player/210806220014717141", PLAYER);
        expect("/matchups/210806220014717141/IN/12", """
                {"char_name":"IN","char_short":"I-No","matchups":[
                  {"char_name":"Sol","char_short":"SO","wins":271,"total_games":441},
                  {"char_name":"Zato-1","char_short":"ZA","wins":101,"total_games":160},
                  {"char_name":"Ky","char_short":"KY","wins":9,"total_games":5},
                  {"char_name":"Nobody","char_short":"NO","wins":0,"total_games":0}
                ]}""");
        expect("/player/210806220014717141/IN/history?count=3&offset=0", """
                {"history":[
                  {"timestamp":"2026-10-26 15:15:55","own_rating_value":10002200,"floor":"0","opponent_name":"JIG","opponent_platform":"PS",
                   "opponent_id":"210915140908498797","opponent_character":"Ramlethal","opponent_character_short":"RA",
                   "opponent_rating_value":10002077,"result_win":true,"opponent_is_legend":true},
                  {"timestamp":"N/A","opponent_name":"Someone","opponent_id":"0","opponent_character":"Sol","opponent_character_short":"SO",
                   "opponent_rating_value":28400,"result_win":false}
                ]}""");
        expect("/matchups/210806220014717141/SO/12", "{\"matchups\":[]}");
        expect("/player/210806220014717141/SO/history?count=3&offset=0", "{\"history\":[]}");

        GgstService service = service();
        GgstProfile profile = service.profile("210806220014717141");

        server.verify();
        assertThat(profile.name()).isEqualTo("Daru");
        assertThat(profile.platform()).isEqualTo("PC");
        assertThat(profile.globalRank()).isEqualTo(1);
        assertThat(profile.tags()).containsExactly("EVO Japan '25");
        assertThat(profile.weeks()).isEqualTo(12);
        assertThat(profile.checkedAt()).isEqualTo(NOW);
        // 레이팅 높은 순, 앞의 두 캐릭터만 자세히
        assertThat(profile.characters()).extracting(GgstProfile.CharacterStats::code).containsExactly("IN", "SO", "KY");
        GgstProfile.CharacterStats ino = profile.characters().getFirst();
        assertThat(ino.rank()).isEqualTo(new GgstRank("Vanquisher III Vindex", "vanquisher", 2_205, "DR"));
        assertThat(ino.legend()).isTrue();
        assertThat(ino.characterRank()).isEqualTo(1);
        // 이긴 수가 경기 수보다 많은 줄은 경기 수로 줄이고, 경기가 없는 줄은 뺀다
        assertThat(ino.detail().matchups()).extracting(GgstProfile.Matchup::code).containsExactly("SO", "ZA", "KY");
        assertThat(ino.detail().matchups().get(2)).isEqualTo(new GgstProfile.Matchup("KY", "Ky", 5, 5));
        assertThat(ino.detail().wins()).isEqualTo(271 + 101 + 5);
        assertThat(ino.detail().games()).isEqualTo(441 + 160 + 5);
        GgstProfile.Match first = ino.detail().recent().getFirst();
        assertThat(first.at()).isEqualTo(Instant.parse("2026-10-26T15:15:55Z"));
        assertThat(first.win()).isTrue();
        assertThat(first.opponentId()).isEqualTo("210915140908498797");
        assertThat(first.opponentPlatform()).isEqualTo("PS");
        assertThat(first.opponentRank().name()).isEqualTo("Vanquisher III Vindex");
        assertThat(first.opponentLegend()).isTrue();
        GgstProfile.Match second = ino.detail().recent().get(1);
        assertThat(second.at()).isNull();
        assertThat(second.opponentId()).isNull();
        assertThat(second.opponentRank().name()).isEqualTo("Platinum 3");
        GgstProfile.CharacterStats sol = profile.characters().get(1);
        assertThat(sol.detail().games()).isZero();
        GgstProfile.CharacterStats ky = profile.characters().get(2);
        assertThat(ky.detail()).isNull();
        assertThat(ky.detailFailed()).isFalse();
        assertThat(ky.rank().family()).isEqualTo("unranked");
        assertThat(profile.wins()).isEqualTo(ino.detail().wins());
        assertThat(profile.games()).isEqualTo(ino.detail().games());

        // 같은 플레이어는 잠시 다시 묻지 않는다
        server.reset();
        assertThat(service.profile("210806220014717141")).isSameAs(profile);
        server.verify();
    }

    @Test
    void showsOtherCharactersWhenOneFailsAndAsksAgainNextTime() {
        GgstService service = service();
        for (int round = 0; round < 2; round++) {
            expect("/player/210806220014717141", PLAYER);
            // 상성을 받지 못하면 그 캐릭터의 최근 경기는 묻지 않는다
            server.expect(requestTo(API + "/matchups/210806220014717141/IN/12")).andRespond(withServerError());
            expect("/matchups/210806220014717141/SO/12", "{\"matchups\":[{\"char_name\":\"Ky\",\"char_short\":\"KY\",\"wins\":3,\"total_games\":4}]}");
            expect("/player/210806220014717141/SO/history?count=3&offset=0", "{\"history\":[]}");

            GgstProfile profile = service.profile("210806220014717141");

            server.verify();
            server.reset();
            GgstProfile.CharacterStats ino = profile.characters().getFirst();
            assertThat(ino.detailFailed()).isTrue();
            assertThat(ino.detail()).isNull();
            assertThat(profile.characters().get(1).detail().games()).isEqualTo(4);
            assertThat(profile.games()).isEqualTo(4);
        }
    }

    @Test
    void saysWhenThePlayerDoesNotExist() {
        server.expect(requestTo(API + "/player/123")).andRespond(withResourceNotFound());

        assertThatThrownBy(() -> service().profile("123"))
                .isInstanceOfSatisfying(UserFacingException.class, e -> {
                    assertThat(e.status()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(e.getMessage()).isEqualTo(GgstService.NOT_FOUND);
                });
    }

    @Test
    void explainsWhenPuddleFarmIsDownOrBusyOrTurnedOff() {
        server.expect(requestTo(API + "/player/search?search_string=x&exact=false")).andRespond(withServerError());
        assertThatThrownBy(() -> service().search("x"))
                .isInstanceOfSatisfying(UserFacingException.class, e -> {
                    assertThat(e.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(e.getMessage()).isEqualTo(PuddleFarmClient.UNAVAILABLE);
                });
        server.reset();

        server.expect(requestTo(API + "/player/search?search_string=x&exact=false")).andRespond(withSuccess("not json", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> service().search("x")).hasMessage(PuddleFarmClient.UNAVAILABLE);
        server.reset();

        // 서버 전체 분당 상한을 넘으면 puddle.farm에 묻지 않는다
        GgstService limited = service(true, 2, 2);
        server.expect(ExpectedCount.times(2), requestTo(org.hamcrest.Matchers.startsWith(API + "/player/search")))
                .andRespond(withSuccess("{\"results\":[]}", MediaType.APPLICATION_JSON));
        limited.search("one");
        limited.search("two");
        assertThatThrownBy(() -> limited.search("three"))
                .isInstanceOfSatisfying(UserFacingException.class, e -> assertThat(e.getMessage()).isEqualTo(PuddleFarmClient.BUSY));
        server.verify();
        server.reset();

        assertThatThrownBy(() -> service(false, 2, 100).search("x")).hasMessage(GgstService.DISABLED);
        assertThatThrownBy(() -> service(false, 2, 100).profile("1")).hasMessage(GgstService.DISABLED);
        server.verify();
    }

    @Test
    void keepsOneRowPerCharacterWhenPuddleFarmRepeatsIt() {
        expect("/player/search?search_string=dup&exact=false", """
                {"results":[
                  {"id":"555","name":"Dup","rating":20000,"char_short":"SO","char_long":"Sol"},
                  {"id":"555","name":"Dup","rating":24400,"char_short":"SO","char_long":"Sol"},
                  {"id":"555","name":"Dup","rating":100,"char_short":"KY","char_long":"Ky"}
                ]}""");
        expect("/player/556", """
                {"id":"556","name":"Dup","ratings":[
                  {"rating":20000,"char_short":"SO","character":"Sol"},
                  {"rating":24400,"char_short":"SO","character":"Sol"},
                  {"rating":100,"char_short":"KY","character":"Ky"}
                ]}""");
        GgstService service = service(true, 0, 100);

        GgstSearch.Player player = service.search("dup").players().getFirst();
        GgstProfile profile = service.profile("556");

        // 화면은 캐릭터 코드로 줄을 구분해서, 같은 코드가 두 번이면 한 줄이 사라지거나 겹친다
        assertThat(player.characters()).extracting(GgstSearch.Character::code).containsExactly("SO", "KY");
        assertThat(player.characters().getFirst().rank().points()).isEqualTo(24_400);
        assertThat(profile.characters()).extracting(GgstProfile.CharacterStats::code).containsExactly("SO", "KY");
        assertThat(profile.characters().getFirst().rank().points()).isEqualTo(24_400);
    }

    /** 응답을 늦게 주는 가짜 puddle.farm (그 사이 다른 요청이 같은 것을 묻는다) */
    private static ResponseCreator slowly(String json) {
        return request -> {
            try {
                Thread.sleep(300);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return withSuccess(json, MediaType.APPLICATION_JSON).createResponse(request);
        };
    }

    private static <T> List<Object> together(int count, Supplier<T> call) throws Exception {
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Object>> futures = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                futures.add(executor.submit(() -> {
                    start.await();
                    try {
                        return (Object) call.get();
                    } catch (RuntimeException e) {
                        return e;
                    }
                }));
            }
            start.countDown();
            List<Object> out = new ArrayList<>();
            for (var future : futures) {
                out.add(future.get());
            }
            return out;
        }
    }

    @Test
    void asksPuddleFarmOnceWhenManyOpenTheSamePlayerTogether() throws Exception {
        // 플레이어 정보·상성·최근 경기를 한 번씩만 기대한다 (두 번 묻으면 실패)
        server.expect(ExpectedCount.once(), requestTo(API + "/player/42")).andRespond(slowly("""
                {"id":"42","name":"Popular","ratings":[{"rating":20000,"char_short":"SO","character":"Sol"}]}"""));
        server.expect(ExpectedCount.once(), requestTo(API + "/matchups/42/SO/12")).andRespond(withSuccess("{\"matchups\":[]}", MediaType.APPLICATION_JSON));
        server.expect(ExpectedCount.once(), requestTo(API + "/player/42/SO/history?count=3&offset=0"))
                .andRespond(withSuccess("{\"history\":[]}", MediaType.APPLICATION_JSON));
        server.expect(ExpectedCount.once(), requestTo(API + "/player/search?search_string=Popular&exact=false"))
                .andRespond(slowly("{\"results\":[{\"id\":\"42\",\"name\":\"Popular\",\"rating\":20000,\"char_short\":\"SO\",\"char_long\":\"Sol\"}]}"));
        GgstService service = service();

        List<Object> profiles = together(12, () -> service.profile("42"));
        List<Object> searches = together(12, () -> service.search("Popular"));

        server.verify();
        assertThat(profiles).allSatisfy(result -> assertThat(result).isInstanceOf(GgstProfile.class));
        assertThat(profiles.stream().distinct()).hasSize(1);
        assertThat(searches).allSatisfy(result -> assertThat(result).isInstanceOf(GgstSearch.class));
        assertThat(searches.stream().distinct()).hasSize(1);
    }

    @Test
    void sharesAFailureWithEveryoneWaitingAndTriesAgainLater() throws Exception {
        server.expect(ExpectedCount.once(), requestTo(API + "/player/search?search_string=down&exact=false"))
                .andRespond(request -> {
                    try {
                        Thread.sleep(300);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    return withServerError().createResponse(request);
                });
        GgstService service = service();

        List<Object> results = together(8, () -> service.search("down"));

        server.verify();
        assertThat(results).allSatisfy(result -> assertThat(result).isInstanceOfSatisfying(UserFacingException.class,
                e -> assertThat(e.getMessage()).isEqualTo(PuddleFarmClient.UNAVAILABLE)));
        // 실패는 담아 두지 않는다: 다음 요청은 다시 묻는다
        server.reset();
        expect("/player/search?search_string=down&exact=false", "{\"results\":[]}");
        assertThat(service.search("down").players()).isEmpty();
        server.verify();
    }

    @Test
    void cutsVeryLongTextAndIgnoresOddValues() {
        String longName = "N".repeat(500);
        expect("/player/9", """
                {"id":9,"name":"%s","platform":"","top_global":-3,"tags":[{"tag":"a"},{"tag":"b"},{"tag":"c"},{"tag":"d"},{"tag":"e"},{"tag":"f"},{"tag":"g"},{"tag":""}],
                 "ratings":[{"rating":"oops","char_short":"SO","character":"Sol"},{"rating":5,"char_short":null,"character":"?"}]}"""
                .formatted(longName));
        expect("/matchups/9/SO/12", "{\"matchups\":\"nope\"}");
        expect("/player/9/SO/history?count=3&offset=0", "{}");

        GgstProfile profile = service().profile("9");

        assertThat(profile.id()).isEqualTo("9");
        assertThat(profile.name()).hasSize(60);
        assertThat(profile.platform()).isNull();
        assertThat(profile.globalRank()).isNull();
        assertThat(profile.tags()).hasSize(6);
        assertThat(profile.characters()).singleElement().satisfies(sol -> {
            assertThat(sol.rank().family()).isEqualTo("unranked");
            assertThat(sol.detail().matchups()).isEmpty();
            assertThat(sol.detail().recent()).isEmpty();
        });
        assertThat(List.of(profile.wins(), profile.games())).containsExactly(0, 0);
    }
}
