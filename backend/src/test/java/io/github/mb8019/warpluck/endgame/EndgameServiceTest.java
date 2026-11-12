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
                .containsExactly("내세로의 도하", "지배와 망각", "취상 작문", "적자생존", "항법과 어둠", "허구의 이치화", "칠흑의 잔음");
        // 지금(11/11) 열려 있는 것: 지배와 망각(종말), 취상 작문(허구), 적자생존(혼돈)
        assertThat(schedule.seasons().stream().filter(s -> !s.startsAt().isAfter(now) && now.isBefore(s.endsAt())))
                .extracting(EndgameSchedule.Season::mode).containsExactlyInAnyOrder("as", "pf", "moc");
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
        assertThat(stale.seasons()).hasSize(7);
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
        assertThat(service.schedule().seasons()).extracting(EndgameSchedule.Season::name).containsExactly("항법과 어둠", "허구의 이치화", "칠흑의 잔음");
        assertThat(service.schedule().stale()).isTrue();

        now = now.plus(Duration.ofMinutes(10));
        expectList();
        expectPost("46861607");
        service.tick();
        server.verify();
        assertThat(service.schedule().stale()).isFalse();
        assertThat(service.schedule().seasons()).hasSize(7);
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
