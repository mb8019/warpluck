package io.github.mb8019.warpluck.limbus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import io.github.mb8019.warpluck.notify.LimbusRewardNotifier;

class LimbusRewardServiceTest {

    private static final String EVENTS = "https://steam.test/events/ajaxgetpartnereventspageable/";
    private static final String REQUEST = EVENTS + "?clan_accountid=0&appid=1973530&offset=0&count=30&l=koreana";

    private MockRestServiceServer server;
    private RestClient client;
    private LimbusRewardNotifier notifier;
    /** 한국 시간 2026년 11월 13일 낮 12시: 11/12 사과 보상(11/26 10:00까지)만 받을 수 있다 */
    private Instant now = Instant.parse("2026-11-13T03:00:00Z");

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = builder.build();
        notifier = mock(LimbusRewardNotifier.class);
    }

    private LimbusRewardService service(boolean enabled, boolean alerts) {
        Clock clock = new Clock() {
            @Override
            public ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return now;
            }
        };
        return new LimbusRewardService(client, new LimbusRewardProperties(enabled, alerts, EVENTS, 1973530, 30, Duration.ofMinutes(30),
                Duration.ofMinutes(5)), notifier, clock);
    }

    private void expectEvents() {
        server.expect(requestTo(REQUEST)).andRespond(withSuccess(LimbusRewardsTest.fixture(), MediaType.APPLICATION_JSON));
    }

    @SuppressWarnings("unchecked")
    @Test
    void showsAndAlertsOnlyRewardsThatCanStillBeClaimed() {
        LimbusRewardService service = service(true, true);
        expectEvents();
        service.tick();
        server.verify();

        LimbusRewardList list = service.rewards();
        assertThat(list.checkedAt()).isEqualTo(now);
        assertThat(list.stale()).isFalse();
        assertThat(list.rewards()).extracting(LimbusRewardList.Reward::items, LimbusRewardList.Reward::until)
                .containsExactly(org.assertj.core.api.Assertions.tuple("광기 ×1,300", Instant.parse("2026-11-26T01:00:00Z")));

        ArgumentCaptor<List<LimbusRewardNotifier.Alert>> alerts = ArgumentCaptor.forClass(List.class);
        verify(notifier).announce(alerts.capture());
        assertThat(alerts.getValue()).singleElement().satisfies(alert -> {
            assertThat(alert.id()).isEqualTo("690899935132909892#0");
            assertThat(alert.name()).isEqualTo("제10회 발푸르기스의 밤 인격 상향 조정 및 전투 기획에 대한 사과 보상");
            assertThat(alert.url()).isEqualTo("https://store.steampowered.com/news/app/1973530/view/690899935132909892?l=koreana");
        });

        // 기한이 지나면 화면에서도 빠진다 (다시 받지 않아도)
        now = Instant.parse("2026-11-26T01:00:00Z");
        assertThat(service.rewards().rewards()).isEmpty();
    }

    @Test
    void checksAgainOnlyAfterTheRefreshInterval() {
        LimbusRewardService service = service(true, false);
        expectEvents();
        service.tick();
        server.verify();
        server.reset();

        // 30분 전에는 묻지 않는다 (요청 기대가 없으니 물으면 실패)
        now = now.plus(Duration.ofMinutes(25));
        service.tick();
        server.verify();

        now = now.plus(Duration.ofMinutes(10));
        expectEvents();
        service.tick();
        server.verify();
        assertThat(service.rewards().checkedAt()).isEqualTo(now);
        // 알림을 꺼 두면 넘기지 않는다
        verify(notifier, never()).announce(anyList());
    }

    @Test
    void keepsWhatItHadWhenSteamFailsAndTriesAgainNextCheck() {
        LimbusRewardService service = service(true, true);
        expectEvents();
        service.tick();
        server.verify();
        server.reset();
        Instant first = now;

        now = now.plus(Duration.ofMinutes(31));
        server.expect(requestTo(REQUEST)).andRespond(withServerError());
        service.tick();
        server.verify();
        server.reset();
        assertThat(service.rewards().stale()).isTrue();
        assertThat(service.rewards().checkedAt()).isEqualTo(first);
        assertThat(service.rewards().rewards()).hasSize(1);

        // 다음 확인(5분 뒤)에 바로 다시 받는다. 모양이 이상한 답도 실패로 본다
        now = now.plus(Duration.ofMinutes(5));
        server.expect(requestTo(REQUEST)).andRespond(withSuccess("{\"success\":2}", MediaType.APPLICATION_JSON));
        service.tick();
        server.verify();
        server.reset();
        assertThat(service.rewards().stale()).isTrue();

        now = now.plus(Duration.ofMinutes(5));
        expectEvents();
        service.tick();
        server.verify();
        assertThat(service.rewards().stale()).isFalse();
    }

    @Test
    void nothingBeforeTheFirstCheckAndNothingWhenOff() {
        LimbusRewardService service = service(false, true);
        service.tick();
        server.verify();
        assertThat(service.rewards().rewards()).isEmpty();
        assertThat(service.rewards().checkedAt()).isNull();
        assertThat(service.rewards().stale()).isFalse();
        verify(notifier, never()).announce(anyList());
    }
}
