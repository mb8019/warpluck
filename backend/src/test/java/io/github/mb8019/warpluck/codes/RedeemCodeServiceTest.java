package io.github.mb8019.warpluck.codes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import io.github.mb8019.warpluck.game.Game;
import tools.jackson.databind.json.JsonMapper;

class RedeemCodeServiceTest {

    private static final String HOYO = "https://hoyo-codes.test";
    private static final String ENNEAD = "https://ennead.test";
    private static final String WUWA = "https://raw.test/wuwa-today/main/data/codes.json";
    private static final RedeemCodeProperties PROPERTIES = new RedeemCodeProperties(true, HOYO, ENNEAD, WUWA, null, List.of(),
            Duration.ofMinutes(30), Duration.ofMinutes(5), Duration.ofSeconds(1));

    private MockRestServiceServer server;
    private RedeemCodeService service;
    private final MutableClock clock = new MutableClock();

    /** 테스트에서 시간을 앞으로 돌릴 수 있는 시계 */
    static final class MutableClock extends Clock {
        Instant now = Instant.parse("2026-10-24T09:00:00Z");

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        service = new RedeemCodeService(builder.build(), PROPERTIES, clock);
    }

    private void respond(String hoyoGame, String hoyoBody, String enneadGame, String enneadBody) {
        server.expect(requestTo(HOYO + "/codes?game=" + hoyoGame)).andRespond(withSuccess(hoyoBody, MediaType.APPLICATION_JSON));
        server.expect(requestTo(ENNEAD + "/mihoyo/" + enneadGame + "/codes")).andRespond(withSuccess(enneadBody, MediaType.APPLICATION_JSON));
    }

    @Test
    void servesTheSavedListToThePageAndRefreshesInTheBackground() {
        java.util.Queue<Runnable> queued = new java.util.ArrayDeque<>();
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        service = new RedeemCodeService(builder.build(), PROPERTIES, clock, queued::add);
        respond("genshin", """
                {"codes":[{"id":1,"code":"FIRSTCODE1","status":"OK","game":"genshin","rewards":""}],"game":"genshin"}""",
                "genshin", """
                {"active":[],"inactive":[]}""");

        // 처음에는 받을 때까지 기다린다
        assertThat(service.codesForPage(Game.GENSHIN).codes()).extracting(RedeemCodes.Code::code).containsExactly("FIRSTCODE1");
        assertThat(queued).isEmpty();
        server.verify();

        // 30분이 지나면 받아 둔 목록을 바로 주고, 새 목록은 뒤에서 받는다 (한 번만)
        clock.now = clock.now.plus(Duration.ofMinutes(31));
        server.reset();
        respond("genshin", """
                {"codes":[{"id":2,"code":"SECONDCODE2","status":"OK","game":"genshin","rewards":""},
                          {"id":1,"code":"FIRSTCODE1","status":"OK","game":"genshin","rewards":""}],"game":"genshin"}""",
                "genshin", """
                {"active":[],"inactive":[]}""");
        RedeemCodes old = service.codesForPage(Game.GENSHIN);
        assertThat(old.codes()).extracting(RedeemCodes.Code::code).containsExactly("FIRSTCODE1");
        assertThat(service.codesForPage(Game.GENSHIN).codes()).hasSize(1);
        assertThat(queued).hasSize(1);

        queued.poll().run();
        server.verify();
        RedeemCodes fresh = service.codesForPage(Game.GENSHIN);
        assertThat(fresh.codes()).extracting(RedeemCodes.Code::code).containsExactly("SECONDCODE2", "FIRSTCODE1");
        assertThat(fresh.checkedAt()).isEqualTo(clock.now);
        assertThat(queued).isEmpty();
    }

    @Test
    void warmsUpEveryGameInTheBackgroundOnStart() {
        java.util.Queue<Runnable> queued = new java.util.ArrayDeque<>();
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        service = new RedeemCodeService(builder.build(), PROPERTIES, clock, queued::add);
        service.warmUp();
        // 게임마다 하나씩, 화면 요청을 기다리게 하지 않고 뒤에서 받는다
        assertThat(queued).hasSize(Game.values().length);
        respond("genshin", """
                {"codes":[{"id":1,"code":"WARMCODE1","status":"OK","game":"genshin","rewards":""}],"game":"genshin"}""",
                "genshin", """
                {"active":[],"inactive":[]}""");
        queued.poll().run();
        server.verify();
        // 미리 받아 둔 목록을 첫 화면 요청에 바로 준다 (다시 묻지 않는다)
        assertThat(service.codesForPage(Game.GENSHIN).codes()).extracting(RedeemCodes.Code::code).containsExactly("WARMCODE1");
        server.verify();

        java.util.Queue<Runnable> off = new java.util.ArrayDeque<>();
        new RedeemCodeService(builder.build(), new RedeemCodeProperties(false, HOYO, ENNEAD, WUWA, null, List.of(), Duration.ofMinutes(30), Duration.ofMinutes(5),
                Duration.ofSeconds(1)), clock, off::add).warmUp();
        assertThat(off).isEmpty();
    }

    @Test
    void keepsShowingTheSavedListWhenTheBackgroundRefreshFails() {
        java.util.Queue<Runnable> queued = new java.util.ArrayDeque<>();
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        service = new RedeemCodeService(builder.build(), PROPERTIES, clock, queued::add);
        respond("genshin", """
                {"codes":[{"id":1,"code":"FIRSTCODE1","status":"OK","game":"genshin","rewards":""}],"game":"genshin"}""",
                "genshin", """
                {"active":[],"inactive":[]}""");
        service.codesForPage(Game.GENSHIN);

        clock.now = clock.now.plus(Duration.ofMinutes(31));
        server.reset();
        server.expect(requestTo(HOYO + "/codes?game=genshin")).andRespond(org.springframework.test.web.client.response.MockRestResponseCreators.withServerError());
        server.expect(requestTo(ENNEAD + "/mihoyo/genshin/codes")).andRespond(org.springframework.test.web.client.response.MockRestResponseCreators.withServerError());
        service.codesForPage(Game.GENSHIN);
        queued.poll().run();
        server.verify();

        RedeemCodes after = service.codesForPage(Game.GENSHIN);
        assertThat(after.codes()).extracting(RedeemCodes.Code::code).containsExactly("FIRSTCODE1");
        assertThat(after.stale()).isTrue();
        // 실패한 뒤 5분 동안은 다시 시작하지 않는다
        assertThat(queued).isEmpty();
    }

    @Test
    void mergesBothSourcesNewestFirstAndDropsExpiredCodes() {
        respond("genshin", """
                {"codes":[
                  {"id":3,"code":"OLDBUTOK","status":"OK","game":"genshin","rewards":"60 Primogems, 5 Hero's Wit"},
                  {"id":9,"code":"newcode99","status":"OK","game":"genshin","rewards":""}],"game":"genshin"}""",
                "genshin", """
                {"active":[{"code":"NEWCODE99","rewards":["Primogems x60","Mora x10000"]},{"code":"ENNEADONLY","rewards":["Primogems x30"]}],
                 "inactive":[{"code":"EXPIRED1","rewards":["Primogems x30"]}]}""");

        RedeemCodes result = service.codes(Game.GENSHIN);

        server.verify();
        assertThat(result.supported()).isTrue();
        assertThat(result.stale()).isFalse();
        assertThat(result.checkedAt()).isEqualTo(clock.now);
        // hoyo-codes의 새 코드(id 큰 것) 먼저, ennead에만 있는 코드는 뒤에. 만료 코드는 없다
        assertThat(result.codes()).extracting(RedeemCodes.Code::code).containsExactly("NEWCODE99", "OLDBUTOK", "ENNEADONLY");
        // 보상은 목록으로 주는 ennead를 먼저 쓰고, 주요 재화 이름은 한국어로
        assertThat(result.codes().get(0).rewards()).containsExactly("원석 ×60", "모라 ×10,000");
        assertThat(result.codes().get(1).rewards()).containsExactly("원석 ×60", "영웅의 경험 ×5");
        assertThat(result.codes().get(0).redeemUrl()).isEqualTo("https://genshin.hoyoverse.com/en/gift?code=NEWCODE99");
    }

    @Test
    void usesEachGamesKeysAndRedeemPages() {
        respond("hkrpg", "{\"codes\":[{\"id\":1,\"code\":\"STARRAILGIFT\",\"status\":\"OK\",\"rewards\":\"Stellar Jade x50\"}]}",
                "starrail", "{\"active\":[],\"inactive\":[]}");
        respond("nap", "{\"codes\":[]}", "zenless", "{\"active\":[{\"code\":\"ZENLESSGIFT\",\"rewards\":[\"Polychrome x60\",\"Dennies x10000\"]}]}");

        RedeemCodes starRail = service.codes(Game.STAR_RAIL);
        RedeemCodes zzz = service.codes(Game.ZZZ);

        server.verify();
        assertThat(starRail.codes()).singleElement().satisfies(code -> {
            assertThat(code.rewards()).containsExactly("성옥 ×50");
            assertThat(code.redeemUrl()).isEqualTo("https://hsr.hoyoverse.com/gift?code=STARRAILGIFT");
        });
        assertThat(zzz.codes()).singleElement().satisfies(code -> {
            assertThat(code.rewards()).containsExactly("폴리크롬 ×60", "데니 ×10,000");
            assertThat(code.redeemUrl()).isEqualTo("https://zenless.hoyoverse.com/redemption?code=ZENLESSGIFT");
        });
    }

    @Test
    void keepsTheListUntilTheRefreshInterval() {
        respond("genshin", "{\"codes\":[{\"id\":1,\"code\":\"FIRSTCODE\",\"status\":\"OK\"}]}", "genshin", "{\"active\":[]}");
        service.codes(Game.GENSHIN);
        clock.now = clock.now.plus(Duration.ofMinutes(29));

        // 30분 전에는 다시 묻지 않는다 (요청 기대가 없으니 물으면 실패)
        assertThat(service.codes(Game.GENSHIN).codes()).extracting(RedeemCodes.Code::code).containsExactly("FIRSTCODE");

        clock.now = clock.now.plus(Duration.ofMinutes(2));
        server.verify();
        server.reset();
        respond("genshin", "{\"codes\":[]}", "genshin", "{\"active\":[]}");
        // 새로 받은 목록에서 빠진 코드(만료)는 사라진다
        assertThat(service.codes(Game.GENSHIN).codes()).isEmpty();
        server.verify();
    }

    @Test
    void showsTheOldListWhenBothSourcesFailAndWaitsBeforeRetrying() {
        respond("genshin", "{\"codes\":[{\"id\":1,\"code\":\"KEEPME123\",\"status\":\"OK\"}]}", "genshin", "{\"active\":[]}");
        Instant first = clock.now;
        service.codes(Game.GENSHIN);

        clock.now = clock.now.plus(Duration.ofMinutes(31));
        server.verify();
        server.reset();
        server.expect(requestTo(HOYO + "/codes?game=genshin")).andRespond(withServerError());
        server.expect(requestTo(ENNEAD + "/mihoyo/genshin/codes")).andRespond(withServerError());
        RedeemCodes stale = service.codes(Game.GENSHIN);

        assertThat(stale.stale()).isTrue();
        assertThat(stale.checkedAt()).isEqualTo(first);
        assertThat(stale.codes()).extracting(RedeemCodes.Code::code).containsExactly("KEEPME123");
        // 실패한 뒤 5분 동안은 다시 묻지 않는다
        clock.now = clock.now.plus(Duration.ofMinutes(4));
        assertThat(service.codes(Game.GENSHIN).stale()).isTrue();
        server.verify();
    }

    @Test
    void oneSourceIsEnough() {
        server.expect(requestTo(HOYO + "/codes?game=genshin")).andRespond(withServerError());
        server.expect(requestTo(ENNEAD + "/mihoyo/genshin/codes"))
                .andRespond(withSuccess("{\"active\":[{\"code\":\"ONLYENNEAD\",\"rewards\":[]}]}", MediaType.APPLICATION_JSON));

        RedeemCodes result = service.codes(Game.GENSHIN);

        assertThat(result.stale()).isFalse();
        assertThat(result.codes()).extracting(RedeemCodes.Code::code).containsExactly("ONLYENNEAD");
    }

    @Test
    void neverFetchedYetMeansNoTime() {
        server.expect(requestTo(HOYO + "/codes?game=genshin")).andRespond(withServerError());
        server.expect(requestTo(ENNEAD + "/mihoyo/genshin/codes")).andRespond(withServerError());

        RedeemCodes result = service.codes(Game.GENSHIN);

        assertThat(result.checkedAt()).isNull();
        assertThat(result.codes()).isEmpty();
        assertThat(result.stale()).isFalse();
    }

    @Test
    void dropsValuesThatAreNotCodes() {
        // 교환 주소에 그대로 넣으므로 영문 대문자·숫자 말고는 버린다
        respond("genshin", """
                {"codes":[{"id":1,"code":"GOOD12345","status":"OK"},{"id":2,"code":"bad code&x=1","status":"OK"},
                          {"id":3,"code":"NOTOKCODE","status":"NOT_OK"},{"id":4,"code":"AB","status":"OK"}]}""",
                "genshin", "{\"active\":[{\"code\":\"<script>\"},{\"code\":null}]}");

        assertThat(service.codes(Game.GENSHIN).codes()).extracting(RedeemCodes.Code::code).containsExactly("GOOD12345");
    }

    /** raw.githubusercontent.com처럼 JSON을 text/plain으로 준다 */
    private void respondWuwa(String body) {
        server.expect(requestTo(WUWA)).andRespond(withSuccess(body, MediaType.TEXT_PLAIN));
    }

    @Test
    void wuwaCodesNewestFirstWithKoreanRewardsAndNoRedeemPage() {
        respondWuwa("""
                {"_meta":{"updatedAt":"2026-10-16T18:15:00-04:00"},
                 "active":[
                  {"addedAt":"2024-05-23","code":"WUTHERINGGIFT","expiresAt":null,
                   "rewards":"50 Astrite, 2 Premium Resonance Potion, 2 Medium Revival Inhaler, 2 Medium Energy Bag, 15,000 Shell Credit"},
                  {"addedAt":"2026-10-20","code":"newcode2026","expiresAt":"2026-10-30","rewards":"100 Astrite, 3 Advanced Sealed Tube"},
                  {"addedAt":"2026-09-01","code":"ENDEDCODE","expiresAt":"2026-10-01","rewards":"60 Astrite"},
                  {"addedAt":"2026-10-21","code":"bad code","rewards":"1 Astrite"}]}""");

        RedeemCodes result = service.codes(Game.WUTHERING_WAVES);

        server.verify();
        assertThat(result.supported()).isTrue();
        assertThat(result.checkedAt()).isEqualTo(clock.now);
        // 새 코드가 위, 만료일이 지난 코드와 코드 모양이 아닌 값은 뺀다
        assertThat(result.codes()).extracting(RedeemCodes.Code::code).containsExactly("NEWCODE2026", "WUTHERINGGIFT");
        RedeemCodes.Code newest = result.codes().get(0);
        assertThat(newest.rewards()).containsExactly("별의 소리 ×100", "고급 비밀음파 통 ×3");
        // 날짜만 있으면 그날 끝(UTC)까지
        assertThat(newest.expiresAt()).isEqualTo(Instant.parse("2026-10-31T00:00:00Z"));
        // 명조는 게임 안에서만 교환한다
        assertThat(newest.redeemUrl()).isNull();
        // 천 단위 쉼표에서 나누지 않고, 스타레일의 '신용 포인트' 규칙이 클램 코인을 건드리지 않는다
        assertThat(result.codes().get(1).rewards())
                .containsExactly("별의 소리 ×50", "특급 공명 촉진제 ×2", "중급 흡입식 소생제 ×2", "중급 에너지 주머니 ×2", "클램 코인 ×15,000");
        assertThat(result.codes().get(1).expiresAt()).isNull();
    }

    @Test
    void expiredCodesDropOutBeforeTheNextRefresh() {
        // 09:20Z에 끝나는 코드
        respondWuwa("{\"active\":[{\"code\":\"SHORTLIVED\",\"expiresAt\":\"2026-10-24T18:20:00+09:00\"},{\"code\":\"WUTHERINGGIFT\"}]}");
        assertThat(service.codes(Game.WUTHERING_WAVES).codes()).extracting(RedeemCodes.Code::code).containsExactly("SHORTLIVED", "WUTHERINGGIFT");

        // 다시 받기 전(30분 안)이라도 만료 시각이 지나면 뺀다 (요청 기대가 없으니 다시 물으면 실패)
        clock.now = clock.now.plus(Duration.ofMinutes(25));
        assertThat(service.codes(Game.WUTHERING_WAVES).codes()).extracting(RedeemCodes.Code::code).containsExactly("WUTHERINGGIFT");
        server.verify();
    }

    @Test
    void wuwaListKeptWhenTheSourceFails() {
        respondWuwa("{\"active\":[{\"code\":\"WUTHERINGGIFT\"}]}");
        service.codes(Game.WUTHERING_WAVES);
        clock.now = clock.now.plus(Duration.ofMinutes(31));
        server.verify();
        server.reset();
        server.expect(requestTo(WUWA)).andRespond(withSuccess("<html>not json</html>", MediaType.TEXT_HTML));

        RedeemCodes stale = service.codes(Game.WUTHERING_WAVES);

        assertThat(stale.stale()).isTrue();
        assertThat(stale.codes()).extracting(RedeemCodes.Code::code).containsExactly("WUTHERINGGIFT");
        server.verify();
    }

    @Test
    void expiryFormats() {
        assertThat(RedeemCodeService.expiry("2026-10-13")).isEqualTo(Instant.parse("2026-10-14T00:00:00Z"));
        assertThat(RedeemCodeService.expiry("2026-10-13T23:59:00+08:00")).isEqualTo(Instant.parse("2026-10-13T15:59:00Z"));
        assertThat(RedeemCodeService.expiry("2026-10-13T23:59:00Z")).isEqualTo(Instant.parse("2026-10-13T23:59:00Z"));
        assertThat(RedeemCodeService.expiry("")).isNull();
        assertThat(RedeemCodeService.expiry("soon")).isNull();
    }

    @Test
    void thousandsSeparatorIsNotARewardSeparator() {
        respond("genshin", "{\"codes\":[{\"id\":1,\"code\":\"BIGMORA1\",\"status\":\"OK\",\"rewards\":\"Mora x10,000, 60 Primogems;Hero's Wit x5\"}]}",
                "genshin", "{\"active\":[]}");

        assertThat(service.codes(Game.GENSHIN).codes().get(0).rewards()).containsExactly("모라 ×10,000", "원석 ×60", "영웅의 경험 ×5");
    }

    @Test
    void disabledAsksNothing() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer none = MockRestServiceServer.bindTo(builder).build();
        RedeemCodeService off = new RedeemCodeService(builder.build(),
                new RedeemCodeProperties(false, HOYO, ENNEAD, WUWA, null, List.of(), Duration.ofMinutes(30), Duration.ofMinutes(5), Duration.ofSeconds(1)), clock);

        RedeemCodes result = off.codes(Game.GENSHIN);

        assertThat(result.supported()).isTrue();
        assertThat(result.checkedAt()).isNull();
        none.verify();
    }

    // ---- 명조: 팬 위키와 직접 넣은 코드

    private static final String WIKI = "https://wiki.test";
    private static final String WIKI_API = WIKI + "/api.php?action=parse&page=Redemption_Code&prop=wikitext&format=json&formatversion=2&redirects=1";

    /** 2026-11-06에 받은 팬 위키 Redemption Code 문서 (사용 가능 표 전부와 만료 표 몇 줄) */
    private static String wikiPage() {
        try (InputStream in = RedeemCodeServiceTest.class.getResourceAsStream("/codes/wuwa-wiki-redemption-code.json")) {
            return JsonMapper.shared().readTree(in.readAllBytes()).path("parse").path("wikitext").asString();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** 사용 가능 표 맨 위에 줄을 더한다 (위키에 새 코드가 올라온 모양) */
    private static String wikiWith(String... rows) {
        String page = wikiPage();
        String header = "!Code !! Server !! Rewards !! Duration\n|-\n";
        int at = page.indexOf(header) + header.length();
        return page.substring(0, at) + String.join("\n|-\n", rows) + "\n|-\n" + page.substring(at);
    }

    private static String wikiRow(String code, String rewards, String discovered, String until) {
        return "|<code>" + code + "</code>||All||{{Card List|" + rewards + "|delim=;}}\n"
                + "| class=\"bg-new text-background\" |Discovered: " + discovered + "<br />'''Valid until: " + until + "'''";
    }

    private static String wikiJson(String wikitext) {
        return JsonMapper.shared().writeValueAsString(Map.of("parse", Map.of("title", "Redemption Code", "wikitext", wikitext)));
    }

    private RedeemCodeService wuwaService(MockRestServiceServer[] holder, List<RedeemCodeProperties.ExtraCode> extra) {
        RestClient.Builder builder = RestClient.builder();
        holder[0] = MockRestServiceServer.bindTo(builder).build();
        return new RedeemCodeService(builder.build(), new RedeemCodeProperties(true, HOYO, ENNEAD, WUWA, WIKI, extra,
                Duration.ofMinutes(30), Duration.ofMinutes(5), Duration.ofSeconds(1)), clock);
    }

    @Test
    void readsTheWikiTables() {
        RedeemCodeService.WikiCodes wiki = RedeemCodeService.wikiCodes(Game.WUTHERING_WAVES, wikiPage()).orElseThrow();

        assertThat(wiki.active()).extracting(RedeemCodes.Code::code).containsExactly("WUTHERINGGIFT");
        RedeemCodes.Code gift = wiki.active().get(0);
        // "Astrite*50" → "별의 소리 ×50", 천 단위 쉼표
        assertThat(gift.rewards()).containsExactly("별의 소리 ×50", "특급 공명 촉진제 ×2", "중급 흡입식 소생제 ×2", "중급 에너지 주머니 ×2", "클램 코인 ×10,000");
        assertThat(gift.expiresAt()).isNull();
        assertThat(gift.redeemUrl()).isNull();
        // 굵게 쓴 코드도 읽는다
        assertThat(wiki.expired()).containsExactlyInAnyOrder("FALLINGSANCTUM", "FINDSENTINEL", "WAKINGMOON", "JOINCARNEVALE", "PTTMYZSOM");
        // 문서 모양이 바뀌어 사용 가능 표가 없으면 받지 못한 것으로 친다
        assertThat(RedeemCodeService.wikiCodes(Game.WUTHERING_WAVES, "nothing here")).isEmpty();
        assertThat(RedeemCodeService.wikiCodes(Game.WUTHERING_WAVES, "")).isEmpty();
    }

    @Test
    void wikiExpiryFormats() {
        // PT는 미국 서부 시간 (여름에는 UTC-7, 겨울에는 UTC-8)
        assertThat(RedeemCodeService.wikiExpiry("Valid until: September 21, 2026 08:59 (PT)")).isEqualTo(Instant.parse("2026-09-21T15:59:00Z"));
        assertThat(RedeemCodeService.wikiExpiry("Valid until: November 8, 2026 08:59 (PT)")).isEqualTo(Instant.parse("2026-11-08T16:59:00Z"));
        assertThat(RedeemCodeService.wikiExpiry("Valid until: June 01, 2025 8:59 (PT)")).isEqualTo(Instant.parse("2025-06-01T15:59:00Z"));
        assertThat(RedeemCodeService.wikiExpiry("Valid until: November 8, 2026 08:59 (UTC+8)")).isEqualTo(Instant.parse("2026-11-08T00:59:00Z"));
        // 날짜만 있으면 그날 끝(UTC)까지
        assertThat(RedeemCodeService.wikiExpiry("Valid until: December 23, 2024'''")).isEqualTo(Instant.parse("2024-12-24T00:00:00Z"));
        assertThat(RedeemCodeService.wikiExpiry("Valid until: Unknown")).isNull();
        assertThat(RedeemCodeService.wikiExpiry("Valid until: Smarch 40, 2026")).isNull();
        assertThat(RedeemCodeService.wikiExpiry("no date")).isNull();
    }

    @Test
    void wuwaMergesExtraWikiAndWuwaToday() {
        clock.now = Instant.parse("2026-11-06T13:00:00Z");
        MockRestServiceServer[] holder = new MockRestServiceServer[1];
        RedeemCodeService wuwa = wuwaService(holder, List.of(
                new RedeemCodeProperties.ExtraCode("trainofsouls", List.of("100 Astrite"), "2026-11-08T08:00:00-08:00"),
                new RedeemCodeProperties.ExtraCode("SCHOOLLIFE", List.of("100 Astrite", "5 Advanced Sealed Tube", "20 Premium Tuner", " "),
                        "2026-11-08T08:00:00-08:00")));
        holder[0].expect(requestTo(WUWA)).andRespond(withSuccess("""
                {"active":[
                  {"addedAt":"2024-05-23","code":"WUTHERINGGIFT","rewards":"50 Astrite"},
                  {"addedAt":"2026-09-19","code":"FALLINGSANCTUM","rewards":"100 Astrite"},
                  {"addedAt":"2026-11-01","code":"TODAYONLY1","rewards":"60 Astrite"}]}""", MediaType.TEXT_PLAIN));
        holder[0].expect(requestTo(WIKI_API)).andRespond(withSuccess(wikiJson(wikiWith(
                wikiRow("TRAINOFSOULS", "Astrite*100;Premium Resonance Potion*3;Advanced Revival Inhaler*2", "November 6, 2026",
                        "November 8, 2026 08:59 (PT)"),
                wikiRow("BLOOMINGFLOWERS", "Astrite*100;Shell Credit*40000;Premium Enclosure Tank*3", "November 6, 2026",
                        "November 8, 2026 08:59 (PT)"))), MediaType.APPLICATION_JSON));

        RedeemCodes result = wuwa.codes(Game.WUTHERING_WAVES);

        holder[0].verify();
        assertThat(result.stale()).isFalse();
        // 직접 넣은 코드 → 위키(새것 먼저) → wuwa-today. 위키가 만료로 옮긴 코드는 wuwa-today에 남아 있어도 뺀다
        assertThat(result.codes()).extracting(RedeemCodes.Code::code)
                .containsExactly("TRAINOFSOULS", "SCHOOLLIFE", "BLOOMINGFLOWERS", "WUTHERINGGIFT", "TODAYONLY1");
        // 위키에 있으면 위키의 보상·만료 시각
        RedeemCodes.Code train = result.codes().get(0);
        assertThat(train.rewards()).containsExactly("별의 소리 ×100", "특급 공명 촉진제 ×3", "고급 흡입식 소생제 ×2");
        assertThat(train.expiresAt()).isEqualTo(Instant.parse("2026-11-08T16:59:00Z"));
        // 위키에 아직 없으면 직접 넣은 값 (빈 보상은 뺀다)
        RedeemCodes.Code school = result.codes().get(1);
        assertThat(school.rewards()).containsExactly("별의 소리 ×100", "고급 비밀음파 통 ×5", "특급 튜너 ×20");
        assertThat(school.expiresAt()).isEqualTo(Instant.parse("2026-11-08T16:00:00Z"));
        assertThat(result.codes().get(2).rewards()).containsExactly("별의 소리 ×100", "클램 코인 ×40,000", "Premium Enclosure Tank ×3");
        // 같은 코드가 두 곳에 있으면 위키 것 (wuwa-today는 보상이 50 Astrite 하나뿐)
        assertThat(result.codes().get(3).rewards()).hasSize(5);
        assertThat(result.codes()).allSatisfy(code -> assertThat(code.redeemUrl()).isNull());

        // 직접 넣은 코드도 만료 시각이 지나면 다시 받기 전이라도 빠진다 (다시 받지 못해 예전 목록을 보여 줄 때도)
        clock.now = Instant.parse("2026-11-08T16:05:00Z");
        holder[0].reset();
        holder[0].expect(requestTo(WUWA)).andRespond(withServerError());
        holder[0].expect(requestTo(WIKI_API)).andRespond(withServerError());
        RedeemCodes later = wuwa.codes(Game.WUTHERING_WAVES);
        holder[0].verify();
        assertThat(later.stale()).isTrue();
        assertThat(later.codes()).extracting(RedeemCodes.Code::code).containsExactly("TRAINOFSOULS", "BLOOMINGFLOWERS", "WUTHERINGGIFT", "TODAYONLY1");
    }

    @Test
    void wuwaOneListIsEnough() {
        MockRestServiceServer[] holder = new MockRestServiceServer[1];
        RedeemCodeService wuwa = wuwaService(holder, List.of());
        // wuwa-today를 받지 못해도 위키만으로
        holder[0].expect(requestTo(WUWA)).andRespond(withServerError());
        holder[0].expect(requestTo(WIKI_API)).andRespond(withSuccess(wikiJson(wikiPage()), MediaType.APPLICATION_JSON));
        RedeemCodes fromWiki = wuwa.codes(Game.WUTHERING_WAVES);
        holder[0].verify();
        assertThat(fromWiki.stale()).isFalse();
        assertThat(fromWiki.codes()).extracting(RedeemCodes.Code::code).containsExactly("WUTHERINGGIFT");

        // 위키 문서 모양이 바뀌었으면 wuwa-today만으로
        clock.now = clock.now.plus(Duration.ofMinutes(31));
        holder[0].reset();
        holder[0].expect(requestTo(WUWA)).andRespond(withSuccess("{\"active\":[{\"code\":\"WUTHERINGGIFT\"},{\"code\":\"FALLINGSANCTUM\"}]}",
                MediaType.TEXT_PLAIN));
        holder[0].expect(requestTo(WIKI_API)).andRespond(withSuccess("{\"parse\":{\"wikitext\":\"moved\"}}", MediaType.APPLICATION_JSON));
        RedeemCodes fromToday = wuwa.codes(Game.WUTHERING_WAVES);
        holder[0].verify();
        assertThat(fromToday.stale()).isFalse();
        assertThat(fromToday.codes()).extracting(RedeemCodes.Code::code).containsExactly("WUTHERINGGIFT", "FALLINGSANCTUM");
    }

    @Test
    void wuwaBothListsDownShowsNothingNew() {
        MockRestServiceServer[] holder = new MockRestServiceServer[1];
        RedeemCodeService wuwa = wuwaService(holder, List.of(new RedeemCodeProperties.ExtraCode("SCHOOLLIFE", List.of(), "2026-11-08T08:00:00-08:00")));
        holder[0].expect(requestTo(WUWA)).andRespond(withServerError());
        holder[0].expect(requestTo(WIKI_API)).andRespond(withSuccess("<html>busy</html>", MediaType.TEXT_HTML));

        RedeemCodes result = wuwa.codes(Game.WUTHERING_WAVES);

        holder[0].verify();
        // 받은 적이 없으면 빈 목록 (직접 넣은 코드는 다른 목록을 받으면 함께 보인다)
        assertThat(result.checkedAt()).isNull();
        assertThat(result.codes()).isEmpty();
    }

    @Test
    void extraCodesNeedACodeAndAnExpiry() {
        MockRestServiceServer[] holder = new MockRestServiceServer[1];
        RedeemCodeService wuwa = wuwaService(holder, Arrays.asList(
                new RedeemCodeProperties.ExtraCode("bad code", List.of("1 Astrite"), "2026-11-08T08:00:00-08:00"),
                new RedeemCodeProperties.ExtraCode("NOEXPIRY", List.of("1 Astrite"), null),
                new RedeemCodeProperties.ExtraCode("BADEXPIRY", List.of("1 Astrite"), "soon"),
                new RedeemCodeProperties.ExtraCode(null, null, null),
                null,
                new RedeemCodeProperties.ExtraCode("GOODCODE1", null, "2026-11-08")));
        holder[0].expect(requestTo(WUWA)).andRespond(withSuccess("{\"active\":[]}", MediaType.TEXT_PLAIN));
        holder[0].expect(requestTo(WIKI_API)).andRespond(withServerError());

        RedeemCodes result = wuwa.codes(Game.WUTHERING_WAVES);

        holder[0].verify();
        assertThat(result.codes()).extracting(RedeemCodes.Code::code).containsExactly("GOODCODE1");
        assertThat(result.codes().get(0).rewards()).isEmpty();
        assertThat(result.codes().get(0).expiresAt()).isEqualTo(Instant.parse("2026-11-09T00:00:00Z"));
    }

    @Test
    void alertsFetchAgainWhenTheListIsOlderThanTheyAllow() {
        respond("genshin", "{\"codes\":[]}", "genshin", "{\"active\":[]}");
        service.codes(Game.GENSHIN);
        server.verify();
        server.reset();

        // 6분 뒤: 화면용(30분)으로는 아직 새것이지만, 알림은 1분보다 오래된 목록이면 다시 받는다
        clock.now = clock.now.plus(Duration.ofMinutes(6));
        respond("genshin", "{\"codes\":[{\"id\":2,\"code\":\"NEWCODE01\",\"status\":\"OK\"}]}", "genshin", "{\"active\":[]}");
        assertThat(service.codes(Game.GENSHIN, Duration.ofMinutes(1)).codes()).extracting(RedeemCodes.Code::code).containsExactly("NEWCODE01");
        server.verify();
        server.reset();
        // 방금 받았으면 다시 묻지 않는다
        assertThat(service.codes(Game.GENSHIN, Duration.ofMinutes(1)).codes()).extracting(RedeemCodes.Code::code).containsExactly("NEWCODE01");
        server.verify();
    }
}
