package io.github.mb8019.warpluck.endgame;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class EndgameServiceTest {

    private static final String BASE = "https://hoyolab.test";
    private static final String LIST = BASE + "/community/post/wapi/getNewsList?gids=6&page_size=50&type=1";
    private static final EndgameProperties PROPERTIES = new EndgameProperties(true, BASE + "/", 3, Duration.ofHours(6), Duration.ofMinutes(10),
            Duration.ofSeconds(1));

    private MockRestServiceServer server;
    private EndgameService service;
    private Instant now = Instant.parse("2026-11-11T08:00:00Z");

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        Clock clock = new Clock() {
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
        };
        service = new EndgameService(builder.build(), PROPERTIES, clock);
    }

    private void expectList() {
        server.expect(requestTo(LIST)).andExpect(header("x-rpc-language", "ko-kr"))
                .andRespond(withSuccess(StarRailEndgameTest.fixture("news-notices.json"), MediaType.APPLICATION_JSON));
    }

    private void expectPost(String id) {
        server.expect(requestTo(BASE + "/community/post/wapi/getPostFull?post_id=" + id))
                .andRespond(withSuccess(StarRailEndgameTest.fixture("post-" + id + ".json"), MediaType.APPLICATION_JSON));
    }

    private void expectPostWith(String id, String content) {
        server.expect(requestTo(BASE + "/community/post/wapi/getPostFull?post_id=" + id))
                .andRespond(withSuccess("{\"retcode\":0,\"data\":{\"post\":{\"post\":{\"content\":\"" + content + "\"}}}}", MediaType.APPLICATION_JSON));
    }

    @Test
    void mergesTheLatestUpdateNoticesNewestFirst() {
        // 공지 목록의 최근 버전 업데이트 안내 3편: 4.7, 4.6, 4.5 (차분화 우주 안내는 뺀다)
        expectList();
        expectPost("47394097");
        expectPost("46861607");
        expectPostWith("46449452", "<p>종말의 환영•선객과 천랑</p><p>2026/08/31 04:00 ~ 2026/10/05 03:59 (서버 시간)</p>");
        service.tick();
        server.verify();

        EndgameSchedule schedule = service.schedule();
        assertThat(schedule.game()).isEqualTo("starrail");
        assertThat(schedule.checkedAt()).isEqualTo(now);
        assertThat(schedule.stale()).isFalse();
        // 끝난 지 14일이 넘은 기수(4.6의 내세로의 도하는 11/2에 끝나서 아직 남고, 4.5의 선객과 천랑은 빠진다)
        assertThat(schedule.seasons()).extracting(EndgameSchedule.Season::name)
                .containsExactly("낙엽귀근", "내세로의 도하", "지배와 망각", "취상 작문", "적자생존", "히든 스테이지", "항법과 어둠", "허구의 이치화", "칠흑의 잔음");
        // 지금(11/11) 열려 있는 것: 지배와 망각(종말), 취상 작문(허구), 적자생존(혼돈), 히든 스테이지(이상 중재)
        assertThat(schedule.seasons().stream().filter(s -> !s.startsAt().isAfter(now) && (s.endsAt() == null || now.isBefore(s.endsAt()))))
                .extracting(EndgameSchedule.Season::mode).containsExactlyInAnyOrder("as", "pf", "moc", "aa");
        // 이상 중재: 4.6 낙엽귀근은 4.7 공지가 올라온 때 끝나고, 4.7 히든 스테이지는 다음 버전(4.8) 점검 예고가 아직 없어서 끝을 모른다
        // (목록의 4.7 점검 예고는 이미 나온 버전이라 쓰지 않는다)
        assertThat(schedule.seasons()).filteredOn(s -> s.mode().equals("aa"))
                .extracting(EndgameSchedule.Season::name, EndgameSchedule.Season::startsAt, EndgameSchedule.Season::endsAt)
                .containsExactly(org.assertj.core.api.Assertions.tuple("낙엽귀근", Instant.ofEpochSecond(1790550006), Instant.ofEpochSecond(1794351603)),
                        org.assertj.core.api.Assertions.tuple("히든 스테이지", Instant.ofEpochSecond(1794351603), null));
    }

    @Test
    void readsANoticeOnceAndChecksAgainAfterTheRefreshInterval() {
        expectList();
        expectPost("47394097");
        expectPost("46861607");
        expectPostWith("46449452", "<p>없음</p>");
        service.tick();
        server.verify();
        server.reset();

        // 6시간 전에는 묻지 않는다 (요청 기대가 없으니 물으면 실패)
        now = now.plus(Duration.ofHours(5));
        service.tick();
        server.verify();

        // 6시간 뒤: 목록만 다시 받고 이미 읽은 공지 본문은 다시 받지 않는다
        now = now.plus(Duration.ofHours(2));
        expectList();
        service.tick();
        server.verify();
        assertThat(service.schedule().checkedAt()).isEqualTo(now);
    }

    @Test
    void keepsTheOldScheduleWhenHoyolabFails() {
        expectList();
        expectPost("47394097");
        expectPost("46861607");
        expectPostWith("46449452", "<p>없음</p>");
        service.tick();
        server.verify();
        server.reset();
        Instant firstCheck = now;

        now = now.plus(Duration.ofHours(7));
        server.expect(requestTo(LIST)).andRespond(withServerError());
        service.tick();
        server.verify();
        EndgameSchedule stale = service.schedule();
        assertThat(stale.stale()).isTrue();
        assertThat(stale.checkedAt()).isEqualTo(firstCheck);
        assertThat(stale.seasons()).hasSize(9);
    }

    @Test
    void aNoticeThatFailsIsTriedAgainNextTime() {
        expectList();
        expectPost("47394097");
        server.expect(requestTo(BASE + "/community/post/wapi/getPostFull?post_id=46861607")).andRespond(withServerError());
        expectPostWith("46449452", "<p>없음</p>");
        service.tick();
        server.verify();
        server.reset();
        // 읽은 것만으로 보여 주고, 받지 못한 공지가 있으니 다음 확인(10분 뒤)에 그 공지만 다시 받는다
        assertThat(service.schedule().seasons()).extracting(EndgameSchedule.Season::name).containsExactly("히든 스테이지", "항법과 어둠", "허구의 이치화", "칠흑의 잔음");
        assertThat(service.schedule().stale()).isTrue();

        now = now.plus(Duration.ofMinutes(10));
        expectList();
        expectPost("46861607");
        service.tick();
        server.verify();
        assertThat(service.schedule().stale()).isFalse();
        assertThat(service.schedule().seasons()).hasSize(9);
    }

    /** 공지 목록 앞에 글을 더한 것 */
    private static String listWith(String... posts) {
        String list = StarRailEndgameTest.fixture("news-notices.json");
        int open = list.indexOf('[', list.indexOf("\"list\"")) + 1;
        assertThat(open).isPositive();
        StringBuilder items = new StringBuilder();
        for (String post : posts) {
            items.append(post).append(", ");
        }
        return list.substring(0, open) + items + list.substring(open);
    }

    private static String item(String id, String subject, Instant created) {
        return "{\"post\": {\"post_id\": \"" + id + "\", \"subject\": \"" + subject + "\", \"created_at\": " + created.getEpochSecond() + "}}";
    }

    @Test
    void arbitrationEndsAtTheNextVersionAndTheNewVersionIsPickedUpSoon() {
        // 12/21: 4.8 점검 예고(12/23 07:00 한국 시간)가 올라와 있다
        now = Instant.parse("2026-12-21T10:00:00Z");
        String preview = item("47900000", "4.8 버전 업데이트 점검 예고", Instant.parse("2026-12-21T06:00:00Z"));
        String previewBody = "{\"retcode\":0,\"data\":{\"post\":{\"post\":{\"content\":\"ko-kr\",\"structured_content\":"
                + "\"[{\\\"insert\\\":\\\"4.8 버전 사전 다운로드가 2026/12/21 15:00 (한국 시간)에 오픈됩니다.\\\\n열차팀은 2026/12/23 07:00 (한국 시간)에 버전 업데이트 점검을 진행할 예정이며\\\"}]\"}}}}";
        server.expect(requestTo(LIST)).andRespond(withSuccess(listWith(preview), MediaType.APPLICATION_JSON));
        expectPost("47394097");
        expectPost("46861607");
        expectPostWith("46449452", "<p>없음</p>");
        server.expect(requestTo(BASE + "/community/post/wapi/getPostFull?post_id=47900000")).andRespond(withSuccess(previewBody, MediaType.APPLICATION_JSON));
        service.tick();
        server.verify();
        server.reset();
        Instant maintenanceStart = Instant.parse("2026-12-22T22:00:00Z");
        assertThat(service.schedule().seasons()).extracting(EndgameSchedule.Season::name)
                .containsExactly("적자생존", "히든 스테이지", "항법과 어둠", "허구의 이치화", "칠흑의 잔음");
        assertThat(service.schedule().seasons().get(1).endsAt()).isEqualTo(maintenanceStart);

        // 점검이 시작된 뒤(6시간 간격이 지나서 다시 받음): 새 버전 공지는 아직 없다. 본문은 다시 받지 않는다
        now = Instant.parse("2026-12-22T22:30:00Z");
        server.expect(requestTo(LIST)).andRespond(withSuccess(listWith(preview), MediaType.APPLICATION_JSON));
        service.tick();
        server.verify();
        server.reset();

        // 10분 뒤: 6시간이 안 됐어도 새 버전 공지를 기다리는 중이라 다시 본다
        now = Instant.parse("2026-12-22T22:40:00Z");
        server.expect(requestTo(LIST)).andRespond(withSuccess(listWith(preview), MediaType.APPLICATION_JSON));
        service.tick();
        server.verify();
        server.reset();

        // 4.8 공지가 올라왔다: 히든 스테이지는 그때 끝나고 새 테마가 열린다 (4.5 공지는 최근 3편에서 빠진다)
        Instant posted = Instant.parse("2026-12-22T23:00:03Z");
        now = Instant.parse("2026-12-22T23:10:00Z");
        server.expect(requestTo(LIST)).andRespond(withSuccess(listWith(item("47910000", "4.8 버전 「새 이야기」 버전 업데이트 안내", posted), preview),
                MediaType.APPLICATION_JSON));
        expectPostWith("47910000", "<p>이번 회차 테마: 「이상 중재•새 무대」</p>");
        service.tick();
        server.verify();
        server.reset();
        assertThat(service.schedule().seasons()).filteredOn(s -> s.mode().equals("aa"))
                .extracting(EndgameSchedule.Season::name, EndgameSchedule.Season::startsAt, EndgameSchedule.Season::endsAt)
                .containsExactly(org.assertj.core.api.Assertions.tuple("히든 스테이지", Instant.ofEpochSecond(1794351603), posted),
                        org.assertj.core.api.Assertions.tuple("새 무대", posted, null));

        // 이제 기다리지 않는다: 10분 뒤에는 묻지 않는다
        now = Instant.parse("2026-12-22T23:20:00Z");
        service.tick();
        server.verify();
    }

    @Test
    void aPreviewThatFailsIsTriedAgainAndOneWithoutATimeLeavesTheEndOpen() {
        now = Instant.parse("2026-12-21T10:00:00Z");
        String preview = item("47900000", "4.8 버전 업데이트 점검 예고", Instant.parse("2026-12-21T06:00:00Z"));
        server.expect(requestTo(LIST)).andRespond(withSuccess(listWith(preview), MediaType.APPLICATION_JSON));
        expectPost("47394097");
        expectPost("46861607");
        expectPostWith("46449452", "<p>없음</p>");
        server.expect(requestTo(BASE + "/community/post/wapi/getPostFull?post_id=47900000")).andRespond(withServerError());
        service.tick();
        server.verify();
        server.reset();
        assertThat(service.schedule().stale()).isTrue();
        assertThat(service.schedule().seasons()).filteredOn(s -> s.mode().equals("aa")).extracting(EndgameSchedule.Season::endsAt).containsOnlyNulls();

        // 10분 뒤 다시: 받았지만 점검 시각이 없다 → 끝은 그대로 모름, 더는 다시 받지 않는다
        now = now.plus(Duration.ofMinutes(10));
        server.expect(requestTo(LIST)).andRespond(withSuccess(listWith(preview), MediaType.APPLICATION_JSON));
        expectPostWith("47900000", "<p>점검 일정은 추후 안내</p>");
        service.tick();
        server.verify();
        server.reset();
        assertThat(service.schedule().stale()).isFalse();
        assertThat(service.schedule().seasons()).filteredOn(s -> s.mode().equals("aa")).extracting(EndgameSchedule.Season::endsAt).containsOnlyNulls();
        now = now.plus(Duration.ofMinutes(10));
        service.tick();
        server.verify();
    }

    private void expectVersionPost(String id) {
        server.expect(requestTo(BASE + "/community/post/wapi/getPostFull?post_id=" + id))
                .andRespond(withSuccess(StarRailEndgameTest.fixture("version-" + id + ".json"), MediaType.APPLICATION_JSON));
    }

    @Test
    void keepsTheVersionsOfTheNoticesForTheIncomeScreen() {
        // 아직 받기 전
        assertThat(service.versions().versions()).isEmpty();
        assertThat(service.versions().checkedAt()).isNull();

        expectList();
        expectVersionPost("47394097");
        expectVersionPost("46861607");
        expectPostWith("46449452", "<p>종말의 환영•선객과 천랑</p><p>2026/08/31 04:00 ~ 2026/10/05 03:59 (서버 시간)</p>");
        service.tick();
        server.verify();

        EndgameService.Versions versions = service.versions();
        assertThat(versions.checkedAt()).isEqualTo(now);
        assertThat(versions.stale()).isFalse();
        // 새것 먼저. 4.5 공지에는 기간이 없어서(흉내 본문) 공지가 올라온 때부터 4.6이 시작한 때까지로 본다
        assertThat(versions.versions()).extracting(StarRailVersion::label, StarRailVersion::startsAt, StarRailVersion::endsAt).containsExactly(
                org.assertj.core.api.Assertions.tuple("4.7", Instant.parse("2026-11-10T22:00:00Z"), Instant.parse("2026-12-22T22:00:00Z")),
                org.assertj.core.api.Assertions.tuple("4.6", Instant.parse("2026-09-27T22:00:00Z"), Instant.parse("2026-11-10T22:00:00Z")),
                org.assertj.core.api.Assertions.tuple("4.5", Instant.ofEpochSecond(1787698803), Instant.parse("2026-09-27T22:00:00Z")));
        assertThat(versions.versions().get(0).loginTickets()).isEqualTo(20);
        assertThat(versions.versions().get(2).rewards()).isEmpty();
        // 끝난 지 오래된 기수도 남긴다 (지난 버전의 재화를 셀 때 쓴다). 화면에 주는 일정에서는 빠진다
        assertThat(versions.seasons()).extracting(EndgameSchedule.Season::name).containsExactly("선객과 천랑");
        assertThat(service.schedule().seasons()).isEmpty();
        // 목록에 4.8이라는 이름이 아직 없다
        assertThat(versions.nextLabel()).isNull();
        assertThat(versions.nextVersion()).isNull();
    }

    @Test
    void knowsTheNextVersionOnceItsNameOrMaintenanceShowsUp() {
        now = Instant.parse("2026-12-21T10:00:00Z");
        // "4.8 버전 상점 신상 출시"가 먼저 올라오고, 이틀 전에 점검 예고가 올라온다
        String shop = item("47758004", "4.8 버전 상점 신상 출시", Instant.parse("2026-12-11T11:50:00Z"));
        String preview = item("47900000", "4.8 버전 업데이트 점검 예고", Instant.parse("2026-12-21T06:00:00Z"));
        String previewBody = "{\"retcode\":0,\"data\":{\"post\":{\"post\":{\"content\":\"ko-kr\",\"structured_content\":"
                + "\"[{\\\"insert\\\":\\\"열차팀은 2026/12/23 07:00 (한국 시간)에 버전 업데이트 점검을 진행할 예정이며\\\"}]\"}}}}";
        server.expect(requestTo(LIST)).andRespond(withSuccess(listWith(preview, shop), MediaType.APPLICATION_JSON));
        expectVersionPost("47394097");
        expectPostWith("46861607", "<p>없음</p>");
        expectPostWith("46449452", "<p>없음</p>");
        server.expect(requestTo(BASE + "/community/post/wapi/getPostFull?post_id=47900000")).andRespond(withSuccess(previewBody, MediaType.APPLICATION_JSON));
        service.tick();
        server.verify();

        EndgameService.Versions versions = service.versions();
        assertThat(versions.nextLabel()).isEqualTo("4.8");
        assertThat(versions.nextVersion()).isEqualTo(Instant.parse("2026-12-22T22:00:00Z"));
        // 기간이 없는 공지(흉내 본문)의 끝: 4.6은 4.7이 시작한 때
        assertThat(versions.versions()).extracting(StarRailVersion::label, StarRailVersion::endsAt).containsExactly(
                org.assertj.core.api.Assertions.tuple("4.7", Instant.parse("2026-12-22T22:00:00Z")),
                org.assertj.core.api.Assertions.tuple("4.6", Instant.parse("2026-11-10T22:00:00Z")),
                org.assertj.core.api.Assertions.tuple("4.5", Instant.ofEpochSecond(1790550006)));
    }

    @Test
    void nothingBeforeTheFirstCheckAndNothingWhenOff() {
        assertThat(service.schedule().seasons()).isEmpty();
        assertThat(service.schedule().checkedAt()).isNull();
        assertThat(service.schedule().stale()).isFalse();

        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer none = MockRestServiceServer.bindTo(builder).build();
        EndgameService off = new EndgameService(builder.build(),
                new EndgameProperties(false, BASE, 3, Duration.ofHours(6), Duration.ofMinutes(10), Duration.ofSeconds(1)), Clock.systemUTC());
        off.tick();
        none.verify();
        assertThat(off.schedule().seasons()).isEmpty();
    }
}
