package io.github.mb8019.warpluck.party;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.servlet.http.Cookie;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

import tools.jackson.databind.json.JsonMapper;

import io.github.mb8019.warpluck.account.Account;
import io.github.mb8019.warpluck.account.AccountStore;
import io.github.mb8019.warpluck.account.DiscordOAuth.DiscordUser;
import io.github.mb8019.warpluck.account.Sessions;
import io.github.mb8019.warpluck.party.PartyStore.Result;

/** 보스 파티의 흐름 전체: 만들기, 참가·탈퇴, 체크, 초기화, 나가기·내보내기, 남의 파티에 손대지 못하기 */
@SpringBootTest(properties = {"warpluck.ai.api-key=", "warpluck.limbus.enabled=false", "warpluck.enka.enabled=false", "warpluck.codes.enabled=false",
        "warpluck.account.discord-client-id=123456789012345678", "warpluck.account.discord-client-secret=test_secret_0123456789abcdef"})
@AutoConfigureMockMvc
class PartyApiTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private MockMvc mvc;
    @Autowired
    private AccountStore accounts;
    @Autowired
    private Sessions sessions;
    @Autowired
    private PartyStore store;
    @Autowired
    private JdbcClient jdbc;

    private record User(Account account, Cookie cookie) {
    }

    private User user(String name) {
        Account account = accounts.login(new DiscordUser(String.valueOf(100_000_000_000_000_000L + Math.abs(UUID.randomUUID().getMostSignificantBits() % 1_000_000_000_000_000L)), name, null, null), Instant.now());
        return new User(account, new Cookie(Sessions.COOKIE, sessions.start(account, false).getValue()));
    }

    private ResultActions send(User user, HttpMethod method, String path, Object body) throws Exception {
        var request = request(method, "/api/party" + path).cookie(user.cookie());
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body instanceof String text ? text : JSON.writeValueAsString(body));
        }
        return mvc.perform(request);
    }

    private ResultActions post(User user, String path, Object body) throws Exception {
        return send(user, HttpMethod.POST, path, body);
    }

    private ResultActions put(User user, String path, Object body) throws Exception {
        return send(user, HttpMethod.PUT, path, body);
    }

    private <T> T read(User user, String path) throws Exception {
        return JsonPath.read(send(user, HttpMethod.GET, "", null).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), path);
    }

    /** 파티를 만들고 번호를 돌려준다 */
    private String create(User user, String name) throws Exception {
        post(user, "", Map.of("game", "maplestory", "name", name)).andExpect(status().isOk());
        List<String> ids = read(user, "$.parties[*].id");
        return ids.getLast();
    }

    private void join(User leader, User friend) throws Exception {
        List<String> ids = read(leader, "$.parties[*].id");
        post(friend, "/" + ids.getLast() + "/join", null).andExpect(status().isOk());
    }

    @Test
    void membersSeeTheDiscordProfileOfEachOther() throws Exception {
        String discordId = "900000000000000777";
        String avatar = "8342729096ea3675442027381ff50dfe";
        Account account = accounts.login(new DiscordUser(discordId, "민수", "minsu", avatar), Instant.now());
        User a = new User(account, new Cookie(Sessions.COOKIE, sessions.start(account, false).getValue()));
        User b = user("민수");
        create(a, "프로필");
        join(a, b);
        send(b, HttpMethod.GET, "", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.parties[0].members[0].username").value("minsu"))
                .andExpect(jsonPath("$.parties[0].members[0].avatar").value("https://cdn.discordapp.com/avatars/" + discordId + "/" + avatar + ".png?size=64"))
                .andExpect(jsonPath("$.parties[0].members[1].username").value(nullValue()))
                .andExpect(jsonPath("$.parties[0].members[1].avatar").value(nullValue()));
        // 사진을 지우고 다시 로그인하면 지금 것으로 바뀐다
        accounts.login(new DiscordUser(discordId, "민수2", "minsu2", null), Instant.now());
        send(b, HttpMethod.GET, "", null)
                .andExpect(jsonPath("$.parties[0].members[0].name").value("민수2"))
                .andExpect(jsonPath("$.parties[0].members[0].username").value("minsu2"))
                .andExpect(jsonPath("$.parties[0].members[0].avatar").value(nullValue()));
    }

    @Test
    void anyGamePartyHasAGameNameATimeAndAMemo() throws Exception {
        User a = user("민수");
        User b = user("지영");
        post(a, "", Map.of("game", "etc", "name", " 리그  오브 레전드 ", "time", "토요일 밤 9시", "memo", "초보\n환영")).andExpect(status().isOk())
                .andExpect(jsonPath("$.parties[0].name").value("리그 오브 레전드"))
                .andExpect(jsonPath("$.parties[0].time").value("토요일 밤 9시"))
                .andExpect(jsonPath("$.parties[0].memo").value("초보 환영"));
        String id = read(a, "$.parties[0].id");
        // 참가하기 전에도 시간과 메모가 보인다
        assertThat(this.<List<String>>read(b, "$.open[?(@.id == '" + id + "')].time")).containsExactly("토요일 밤 9시");
        assertThat(this.<List<String>>read(b, "$.open[?(@.id == '" + id + "')].memo")).containsExactly("초보 환영");
        join(a, b);
        put(b, "/" + id, Map.of("name", "남의 것")).andExpect(status().isForbidden());
        put(a, "/" + id, Map.of("name", "가".repeat(30), "time", "나".repeat(30), "memo", "다".repeat(100))).andExpect(status().isOk())
                .andExpect(jsonPath("$.parties[0].name").value("가".repeat(30)))
                .andExpect(jsonPath("$.parties[0].memo").value("다".repeat(100)));
        // 시간과 메모를 모르는 예전 화면이 이름만 바꾸면 그대로 남는다
        put(a, "/" + id, Map.of("name", "롤")).andExpect(status().isOk())
                .andExpect(jsonPath("$.parties[0].name").value("롤"))
                .andExpect(jsonPath("$.parties[0].time").value("나".repeat(30)))
                .andExpect(jsonPath("$.parties[0].memo").value("다".repeat(100)));
        // 비우면 지워진다 (보이지 않는 글자뿐이어도)
        put(a, "/" + id, Map.of("name", "발로란트", "time", "  ", "memo", "\u200b")).andExpect(status().isOk())
                .andExpect(jsonPath("$.parties[0].time").value(nullValue()))
                .andExpect(jsonPath("$.parties[0].memo").value(nullValue()));
        for (Map<String, String> bad : List.of(Map.of("name", " "), Map.of("name", "가".repeat(31)), Map.of("name", "게임", "time", "가".repeat(31)),
                Map.of("name", "게임", "memo", "가".repeat(101)), Map.of("name", "게임", "memo", "가".repeat(5000)))) {
            put(a, "/" + id, bad).andExpect(status().isBadRequest());
            Map<String, String> body = new java.util.HashMap<>(bad);
            body.put("game", "etc");
            post(a, "", body).andExpect(status().isBadRequest());
        }
        // 보스를 골라 만들면 그 보스가 들어 있다
        User c = user("현우");
        post(c, "", Map.of("game", "maplestory", "name", "검마", "boss", " 하드  검은 마법사", "period", "month")).andExpect(status().isOk())
                .andExpect(jsonPath("$.parties[0].bosses[0].name").value("하드 검은 마법사"))
                .andExpect(jsonPath("$.parties[0].bosses[0].period").value("month"));
        for (Map<String, String> bad : List.of(Map.of("boss", "하드 윌"), Map.of("boss", " ", "period", "week"), Map.of("boss", "가".repeat(31), "period", "week"), Map.of("boss", "윌", "period", "day"))) {
            Map<String, String> body = new java.util.HashMap<>(bad);
            body.putAll(Map.of("game", "maplestory", "name", "파티"));
            post(c, "", body).andExpect(status().isBadRequest());
        }
        assertThat(this.<List<String>>read(c, "$.parties[*].id")).hasSize(1);
        // 게임 이름만 적어도 된다. 다른 게임의 파티에는 시간과 메모가 들어가지 않는다
        post(a, "", Map.of("game", "etc", "name", "마인크래프트")).andExpect(status().isOk()).andExpect(jsonPath("$.parties[1].time").value(nullValue()));
        post(a, "", Map.of("game", "lostark", "name", "레이드", "time", "9시", "memo", "메모")).andExpect(status().isOk())
                .andExpect(jsonPath("$.parties[2].time").value(nullValue())).andExpect(jsonPath("$.parties[2].memo").value(nullValue()));
    }

    @Test
    void onePersonHasPartiesOfSeveralGames() throws Exception {
        User a = user("민수");
        User b = user("지영");
        for (String game : List.of("starrail", "maplestory", "starrail")) {
            post(a, "", Map.of("game", game, "name", "파티")).andExpect(status().isOk());
        }
        assertThat(this.<List<String>>read(a, "$.parties[*].game")).containsExactly("starrail", "maplestory", "starrail");
        for (String game : List.of("", "Star Rail", "게임", "a".repeat(21), "\u0000")) {
            post(a, "", Map.of("game", game, "name", "파티")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value("게임을 골라 주세요."));
        }
        post(a, "", Map.of("name", "파티")).andExpect(status().isBadRequest());
    }

    @Test
    void anyoneLoggedInJoinsWithoutALinkAndSeesTheChecks() throws Exception {
        User a = user("민수");
        User b = user("지영");
        String party = create(a, "  목요일\n 파티 ");
        // 참가하기 전에 누가 있는지 보인다. 내가 들어가 있는 파티는 참가할 파티 목록에 없다
        assertThat(this.<List<String>>read(a, "$.open[?(@.id=='" + party + "')].id")).isEmpty();
        assertThat(this.<List<String>>read(b, "$.open[?(@.id=='" + party + "')].name")).containsExactly("목요일 파티");
        assertThat(this.<List<String>>read(b, "$.open[?(@.id=='" + party + "')].members[*].name")).containsExactly("민수");
        assertThat(this.<List<Boolean>>read(b, "$.open[?(@.id=='" + party + "')].full")).containsExactly(false);

        post(b, "/" + party + "/join", null).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.parties[0].members[*].name", contains("민수", "지영")))
                .andExpect(jsonPath("$.parties[0].members[*].me", contains(false, true)));
        assertThat(this.<List<String>>read(b, "$.open[?(@.id=='" + party + "')].id")).isEmpty();
        // 두 번 눌러도 한 번이다
        post(b, "/" + party + "/join", null).andExpect(status().isOk()).andExpect(jsonPath("$.parties[0].members", hasSize(2)));

        post(b, "/" + party + "/bosses", Map.of("name", "하드 루시드", "period", "week")).andExpect(status().isOk());
        post(a, "/" + party + "/bosses", Map.of("name", "하드 루시드", "period", "week")).andExpect(jsonPath("$.parties[0].bosses", hasSize(1)));
        post(a, "/" + party + "/bosses", Map.of("name", "하드 검은 마법사", "period", "month")).andExpect(jsonPath("$.parties[0].bosses", hasSize(2)));
        String boss = read(a, "$.parties[0].bosses[0].id");

        String mine = read(a, "$.parties[0].members[0].id");
        put(a, "/" + party + "/bosses/" + boss + "/going", Map.of("on", true)).andExpect(status().isOk());
        put(a, "/" + party + "/bosses/" + boss + "/going", Map.of("on", true)).andExpect(status().isOk());
        assertThat(this.<List<String>>read(b, "$.parties[0].bosses[0].going")).containsExactly(mine);
        put(b, "/" + party + "/bosses/" + boss + "/cleared", Map.of("on", true)).andExpect(status().isOk());
        assertThat(this.<Boolean>read(a, "$.parties[0].bosses[0].cleared")).isTrue();
        put(a, "/" + party + "/bosses/" + boss + "/going", Map.of("on", false)).andExpect(jsonPath("$.parties[0].bosses[0].going", hasSize(0)));
        put(a, "/" + party + "/bosses/" + boss + "/cleared", Map.of("on", false)).andExpect(jsonPath("$.parties[0].bosses[0].cleared").value(false));
        send(b, HttpMethod.DELETE, "/" + party + "/bosses/" + boss, null).andExpect(status().isOk()).andExpect(jsonPath("$.parties[0].bosses", hasSize(1)));

        // 초대 링크가 있던 때에 열어 둔 화면은 이 칸이 있어야 답을 읽는다
        assertThat(this.<String>read(b, "$.parties[0].invite")).isEmpty();

        // 계정 번호는 어디에도 나오지 않는다
        String body = send(b, HttpMethod.GET, "", null).andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain(a.account().id()).doesNotContain(b.account().id());
    }

    @Test
    void checksEmptyThemselvesWhenTheWeekOrMonthTurns() throws Exception {
        User a = user("민수");
        String party = create(a, "초기화");
        Instant week = Instant.parse("2027-01-06T14:59:00Z");
        Instant next = Instant.parse("2027-01-06T15:00:00Z");
        Instant february = Instant.parse("2027-01-31T15:00:00Z");
        String me = a.account().id();
        store.addBoss(me, party, "주간", "week", Instant.now());
        store.addBoss(me, party, "월간", "month", Instant.now());
        for (PartyView.Boss boss : store.parties(me, week).getFirst().bosses()) {
            assertThat(store.setGoing(me, party, boss.id(), true, week)).isEqualTo(Result.OK);
            assertThat(store.setCleared(me, party, boss.id(), true, week)).isEqualTo(Result.OK);
        }
        assertThat(store.parties(me, week).getFirst().bosses()).allMatch(boss -> boss.cleared() && boss.going().size() == 1);
        List<PartyView.Boss> after = store.parties(me, next).getFirst().bosses();
        assertThat(after.get(0)).matches(boss -> !boss.cleared() && boss.going().isEmpty());
        assertThat(after.get(1)).matches(boss -> boss.cleared() && boss.going().size() == 1);
        assertThat(store.parties(me, february).getFirst().bosses()).allMatch(boss -> !boss.cleared() && boss.going().isEmpty());
        // 지난주 체크가 남아 있어도 이번 주에 다시 체크된다
        store.setGoing(me, party, after.get(0).id(), true, next);
        assertThat(store.parties(me, next).getFirst().bosses().get(0).going()).hasSize(1);
    }

    @Test
    void partiesOfDifferentGamesEmptyAtTheirOwnTimes() throws Exception {
        User a = user("민수");
        String me = a.account().id();
        Instant tuesday = Instant.parse("2027-01-05T20:59:00Z");
        for (String game : List.of("lostark", "maplestory", "starrail")) {
            store.create(me, game, game, null, tuesday);
        }
        for (PartyView party : store.parties(me, tuesday)) {
            store.addBoss(me, party.id(), "레이드", "week", tuesday);
            String boss = store.parties(me, tuesday).stream().filter(p -> p.id().equals(party.id())).findFirst().orElseThrow().bosses().getFirst().id();
            store.setGoing(me, party.id(), boss, true, tuesday);
            store.setCleared(me, party.id(), boss, true, tuesday);
        }
        // 수요일 오전 6시, 목요일 0시, 금요일 0시 (한국 시간)에 하나씩 비워진다
        assertThat(left(me, "2027-01-05T20:59:59Z")).containsExactlyInAnyOrder("lostark", "maplestory", "starrail");
        assertThat(left(me, "2027-01-05T21:00:00Z")).containsExactlyInAnyOrder("maplestory", "starrail");
        assertThat(left(me, "2027-01-06T15:00:00Z")).containsExactly("starrail");
        assertThat(left(me, "2027-01-07T15:00:00Z")).isEmpty();
    }

    /** 그때 체크가 남아 있는 파티의 게임 */
    private List<String> left(String account, String at) {
        return store.parties(account, Instant.parse(at)).stream()
                .filter(party -> party.bosses().getFirst().cleared() && !party.bosses().getFirst().going().isEmpty()).map(PartyView::game).toList();
    }

    @Test
    void outsidersCannotChangeAPartyBeforeJoining() throws Exception {
        User a = user("민수");
        User stranger = user("남");
        String party = create(a, "우리");
        post(a, "/" + party + "/bosses", Map.of("name", "윌", "period", "week"));
        String boss = read(a, "$.parties[0].bosses[0].id");
        String member = read(a, "$.parties[0].members[0].id");
        send(stranger, HttpMethod.GET, "", null).andExpect(jsonPath("$.parties", hasSize(0)));
        put(stranger, "/" + party, Map.of("name", "뺏기")).andExpect(status().isNotFound());
        send(stranger, HttpMethod.DELETE, "/" + party, null).andExpect(status().isNotFound());
        post(stranger, "/" + party + "/bosses", Map.of("name", "스우", "period", "week")).andExpect(status().isNotFound());
        send(stranger, HttpMethod.DELETE, "/" + party + "/bosses/" + boss, null).andExpect(status().isNotFound());
        send(stranger, HttpMethod.DELETE, "/" + party + "/members/" + member, null).andExpect(status().isNotFound());
        put(stranger, "/" + party + "/bosses/" + boss + "/going", Map.of("on", true)).andExpect(status().isNotFound());
        put(stranger, "/" + party + "/bosses/" + boss + "/cleared", Map.of("on", true)).andExpect(status().isNotFound());
        // 자기 파티의 주소로 남의 보스를 건드리지 못한다
        String own = create(stranger, "내 것");
        put(stranger, "/" + own + "/bosses/" + boss + "/going", Map.of("on", true)).andExpect(status().isNotFound());
        put(stranger, "/" + own + "/bosses/" + boss + "/cleared", Map.of("on", true)).andExpect(status().isNotFound());
        send(stranger, HttpMethod.DELETE, "/" + own + "/bosses/" + boss, null);
        send(stranger, HttpMethod.DELETE, "/" + own + "/members/" + member, null);
        send(a, HttpMethod.GET, "", null).andExpect(jsonPath("$.parties[0].name").value("우리")).andExpect(jsonPath("$.parties[0].members", hasSize(1)))
                .andExpect(jsonPath("$.parties[0].bosses[0].going", hasSize(0))).andExpect(jsonPath("$.parties[0].bosses[0].cleared").value(false));
        // 로그인하지 않으면 아무것도
        mvc.perform(get("/api/party")).andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/party/" + party)).andExpect(status().isUnauthorized());
        mvc.perform(request(HttpMethod.POST, "/api/party/" + party + "/join")).andExpect(status().isUnauthorized());
        // 보스 이름은 보이지만 누가 가는지와 보스의 번호는 참가한 뒤에 보인다
        assertThat(this.<List<List<String>>>read(stranger, "$.open[?(@.id=='" + party + "')].bosses")).containsExactly(List.of("윌"));
        assertThat(send(stranger, HttpMethod.GET, "", null).andReturn().getResponse().getContentAsString()).doesNotContain(boss).doesNotContain(a.account().id());
    }

    @Test
    void onlyTheLeaderManagesAndLeadershipPassesOn() throws Exception {
        User a = user("민수");
        User b = user("지영");
        User c = user("현우");
        String party = create(a, "우리");
        join(a, b);
        join(a, c);
        String memberB = read(a, "$.parties[0].members[1].id");
        String memberC = read(a, "$.parties[0].members[2].id");
        put(b, "/" + party, Map.of("name", "바꿈")).andExpect(status().isForbidden());
        send(b, HttpMethod.DELETE, "/" + party, null).andExpect(status().isForbidden());
        send(b, HttpMethod.DELETE, "/" + party + "/members/" + memberC, null).andExpect(status().isForbidden());

        // 내보내면 그 파티가 보이지 않고 다시 들어오지 못한다
        send(a, HttpMethod.DELETE, "/" + party + "/members/" + memberC, null).andExpect(status().isOk()).andExpect(jsonPath("$.parties[0].members", hasSize(2)));
        post(c, "/" + party + "/join", null).andExpect(status().isNotFound());
        assertThat(this.<List<String>>read(c, "$.open[?(@.id=='" + party + "')].id")).isEmpty();
        put(a, "/" + party, Map.of("name", "새 이름")).andExpect(jsonPath("$.parties[0].name").value("새 이름"));

        // 파티장이 계정을 지우면 다음 사람이 파티장이 된다
        mvc.perform(delete("/api/account").cookie(a.cookie())).andExpect(status().isOk());
        put(b, "/" + party, Map.of("name", "지영네")).andExpect(status().isOk()).andExpect(jsonPath("$.parties[0].members", hasSize(1)));
        // 마지막 사람이 나가면 파티가 없어진다
        send(b, HttpMethod.DELETE, "/" + party + "/members/" + memberB, null).andExpect(status().isOk()).andExpect(jsonPath("$.parties", hasSize(0)));
        assertThat(jdbc.sql("select count(*) from party where id = :id").param("id", party).query(Integer.class).single()).isZero();
    }

    @Test
    void aRemovedPersonStaysOutEvenWithANewAccount() throws Exception {
        User a = user("민수");
        String party = create(a, "다시 못 옴");
        DiscordUser bad = new DiscordUser("900000000000000778", "분탕", null, null);
        for (int i = 0; i < 2; i++) {
            Account account = accounts.login(bad, Instant.now());
            User b = new User(account, new Cookie(Sessions.COOKIE, sessions.start(account, false).getValue()));
            if (i == 0) {
                post(b, "/" + party + "/join", null).andExpect(status().isOk());
                send(a, HttpMethod.DELETE, "/" + party + "/members/" + this.<String>read(a, "$.parties[0].members[1].id"), null).andExpect(status().isOk());
            }
            post(b, "/" + party + "/join", null).andExpect(status().isNotFound());
            assertThat(this.<List<String>>read(b, "$.open[?(@.id=='" + party + "')].id")).isEmpty();
            mvc.perform(delete("/api/account").cookie(b.cookie())).andExpect(status().isOk());
        }
        // 없는 사람을 내보내도 아무 일이 없다
        send(a, HttpMethod.DELETE, "/" + party + "/members/" + UUID.randomUUID(), null).andExpect(status().isOk());
    }

    @Test
    void whoLeavesCanJoinAgain() throws Exception {
        User a = user("민수");
        User b = user("지영");
        String party = create(a, "드나들기");
        for (int i = 0; i < 2; i++) {
            post(b, "/" + party + "/join", null).andExpect(status().isOk()).andExpect(jsonPath("$.parties", hasSize(1)));
            send(b, HttpMethod.DELETE, "/" + party + "/members/" + this.<String>read(b, "$.parties[0].members[1].id"), null)
                    .andExpect(status().isOk()).andExpect(jsonPath("$.parties", hasSize(0)));
            assertThat(this.<List<String>>read(b, "$.open[?(@.id=='" + party + "')].id")).hasSize(1);
        }
    }

    @Test
    void deletingAnAccountRemovesThePartyItWasAloneIn() throws Exception {
        User a = user("혼자");
        String party = create(a, "혼자");
        mvc.perform(delete("/api/account").cookie(a.cookie())).andExpect(status().isOk());
        assertThat(jdbc.sql("select count(*) from party where id = :id").param("id", party).query(Integer.class).single()).isZero();
    }

    @Test
    void theLeaderDeletesThePartyForEveryone() throws Exception {
        User a = user("민수");
        User b = user("지영");
        String party = create(a, "우리");
        join(a, b);
        send(a, HttpMethod.DELETE, "/" + party, null).andExpect(status().isOk()).andExpect(jsonPath("$.parties", hasSize(0)));
        send(b, HttpMethod.GET, "", null).andExpect(jsonPath("$.parties", hasSize(0)));
    }

    @Test
    void limitsAreKept() throws Exception {
        User a = user("민수");
        for (int i = 0; i < PartyStore.MAX_PARTIES; i++) {
            create(a, "파티" + i);
        }
        post(a, "", Map.of("game", "maplestory", "name", "하나 더")).andExpect(status().isConflict()).andExpect(jsonPath("$.detail").isNotEmpty());
        PartyView party = store.parties(a.account().id(), Instant.now()).getFirst();
        for (int i = 1; i < PartyStore.MAX_MEMBERS; i++) {
            assertThat(store.join(user("친구" + i).account().id(), party.id(), Instant.now())).isEqualTo(Result.OK);
        }
        User late = user("늦은 친구");
        post(late, "/" + party.id() + "/join", null).andExpect(status().isConflict()).andExpect(jsonPath("$.detail").isNotEmpty());
        assertThat(this.<List<Boolean>>read(late, "$.open[?(@.id=='" + party.id() + "')].full")).containsExactly(true);
        for (int i = 0; i < PartyStore.MAX_BOSSES; i++) {
            store.addBoss(a.account().id(), party.id(), "보스" + i, "week", Instant.now());
        }
        post(a, "/" + party.id() + "/bosses", Map.of("name", "하나 더", "period", "week")).andExpect(status().isConflict());
    }

    @Test
    void strangeInputIsRefusedWithAMessage() throws Exception {
        User a = user("민수");
        String party = create(a, "우리");
        for (String name : List.of("", "   ", "\u0000", "\u202e\u200b", "가".repeat(21), "가".repeat(500))) {
            post(a, "", Map.of("game", "maplestory", "name", name)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").isNotEmpty());
        }
        post(a, "", "{}").andExpect(status().isBadRequest());
        post(a, "", "[]").andExpect(status().is4xxClientError());
        post(a, "", "null").andExpect(status().is4xxClientError());
        post(a, "/" + party + "/bosses", Map.of("name", "윌", "period", "day")).andExpect(status().isBadRequest());
        post(a, "/" + party + "/bosses", Map.of("name", "가".repeat(31), "period", "week")).andExpect(status().isBadRequest());
        post(a, "/nope/bosses", Map.of("name", "윌", "period", "week")).andExpect(status().isNotFound());
        put(a, "/" + party + "/bosses/nope/going", Map.of("on", true)).andExpect(status().isNotFound());
        post(a, "/" + party + "/bosses", Map.of("name", "윌", "period", "week"));
        String boss = read(a, "$.parties[0].bosses[0].id");
        put(a, "/" + party + "/bosses/" + boss + "/going", "{}").andExpect(status().isBadRequest());
        for (String id : List.of("nope", "a".repeat(36), UUID.randomUUID().toString(), "a".repeat(2000))) {
            post(a, "/" + id + "/join", null).andExpect(status().isNotFound());
        }
        // 예전 화면이 부르던 초대 주소: 없는 주소로 거절한다
        post(a, "/join", Map.of("invite", "a".repeat(20))).andExpect(status().is4xxClientError());
        post(a, "/invited", Map.of("invite", "a".repeat(20))).andExpect(status().is4xxClientError());
    }
}
