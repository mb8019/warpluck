package io.github.mb8019.warpluck.lostark;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.web.client.RestClient;

/** 자료는 2027-01-02에 받은 진짜 목록 페이지에서 목록 부분만 잘라 둔 것 */
class LostArkNewsServiceTest {

    private static final Instant NOW = Instant.parse("2027-01-02T10:00:00Z");

    /** 주소 → 페이지. 없으면 503 (점검 중) */
    private final Map<String, String> site = new HashMap<>();
    private final List<String> asked = new ArrayList<>();
    private Instant now = NOW;
    private LostArkNewsService service;

    private static String page(String name) {
        try (var in = LostArkNewsServiceTest.class.getResourceAsStream("/lostark/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @BeforeEach
    void setUp() {
        site.put("/News/Event/Now?page=1", page("events-1.html"));
        site.put("/News/Event/Now?page=2", page("events-2.html"));
        site.put("/News/Event/Now?page=3", page("events-3.html"));
        site.put(LostArkNewsService.MAINTENANCE, page("maintenance.html"));
        site.put(LostArkNewsService.NOTICES, page("notices.html"));
        site.put("/News/Notice/Views/13632", page("maintenance-13632.html"));
        // 나머지 점검 공지는 본문만 있고 시간이 없는 것으로 둔다
        java.util.regex.Matcher posts = java.util.regex.Pattern.compile("/News/Notice/Views/\\d+").matcher(page("maintenance.html"));
        while (posts.find()) {
            site.putIfAbsent(posts.group(), body("점검 안내"));
        }
        RestClient client = RestClient.builder().requestInterceptor((request, body, next) -> {
            String path = request.getURI().getRawPath() + (request.getURI().getRawQuery() == null ? "" : "?" + request.getURI().getRawQuery());
            asked.add(path);
            String html = site.get(path);
            var response = new MockClientHttpResponse((html == null ? "점검 중" : html).getBytes(StandardCharsets.UTF_8),
                    html == null ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.OK);
            response.getHeaders().setContentType(MediaType.TEXT_HTML);
            return response;
        }).build();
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
        service = new LostArkNewsService(client, new LostArkProperties(true, "https://example.test/", Duration.ofMinutes(30), null, null), clock);
    }

    @Test
    void readsEveryEventPageAndSplitsShopSales() {
        service.tick();
        LostArkNews news = service.news();

        assertThat(news.checkedAt()).isEqualTo(NOW);
        assertThat(news.stale()).isFalse();
        // 끝나는 때가 가까운 것 먼저, 끝을 모르는 것(아크 부스터: 시작만 적혀 있다)은 맨 뒤. 기간이 끝난 사전등록은 쿠폰 확인 기간(3월 17일까지)으로 남는다
        assertThat(news.events()).extracting(LostArkNews.Event::title, event -> String.valueOf(event.endsAt())).containsExactly(
                tuple("크리스마스&신년 핫타임", "2027-01-03T21:00:00Z"),
                tuple("로스트아크 치지직 DROPS", "2027-01-05T20:59:00Z"),
                tuple("떠오르는 새해! 일리오스 섬 등장", "2027-01-12T21:00:00Z"),
                tuple("겨울 눈꽃 페스타 룰렛 이벤트", "2027-01-19T21:00:00Z"),
                tuple("겨울 눈꽃 페스타 PC방 파티 타임", "2027-03-02T21:00:00Z"),
                tuple("로스트아크 <신들의 전쟁> 사전등록", "2026-12-22T21:00:00Z"),
                tuple("페이토 눈꽃 축제", "2027-03-16T21:00:00Z"),
                tuple("트레이서 업데이트&성장 이벤트", "2027-04-13T21:00:00Z"),
                tuple("아크 부스터 & 아크 부스터 플러스", "null"));
        assertThat(news.shop()).extracting(LostArkNews.Event::title, event -> String.valueOf(event.endsAt())).containsExactly(
                tuple("겨울의 추억 패키지", "2027-01-12T21:00:00Z"),
                tuple("트레이서 오픈 아바타", "2027-02-02T21:00:00Z"),
                tuple("전설 아바타 「신화」", "null"));
        LostArkNews.Event drops = news.events().get(1);
        assertThat(drops.url()).isEqualTo("https://lostark.game.onstove.com/Event/Promotion/Drops/261223");
        assertThat(drops.extra()).containsExactly(new LostArkNews.Extra("드롭스 보상 신청", Instant.parse("2027-01-24T14:59:00Z")));
        assertThat(news.events().get(0).url()).isEqualTo("https://lostark.game.onstove.com/News/Notice/Views/13628");
    }

    @Test
    void readsMaintenanceTimesFromThePost() {
        service.tick();
        assertThat(service.news().maintenance()).hasSize(LostArkNewsService.SHOWN_MAINTENANCE);
        assertThat(service.news().maintenance().getFirst().title()).isEqualTo("12월 30일(수) 정기 점검 안내");
        LostArkNews.Maintenance christmas = service.news().maintenance().stream().filter(one -> one.id().endsWith("/13632")).findFirst().orElseThrow();
        assertThat(christmas.startsAt()).isEqualTo("2026-12-24T21:00:00Z");
        assertThat(christmas.endsAt()).isEqualTo("2026-12-24T22:00:00Z");

        // 끝난 점검의 공지는 다시 열지 않는다. 시간을 못 읽은 공지는 다시 연다
        asked.clear();
        now = NOW.plus(Duration.ofMinutes(31));
        service.tick();
        assertThat(asked).doesNotContain("/News/Notice/Views/13632").contains("/News/Notice/Views/13640");
    }

    @Test
    void readsAPostAgainWhenTheMaintenanceIsExtendedOrWasNotReceived() {
        String path = "/News/Notice/Views/13640";
        site.put(path, body("[점검 시간] 2027-01-02(토) 06:00 ~ 10:00"));
        now = Instant.parse("2027-01-02T00:45:00Z");
        service.tick();
        assertThat(maintenanceOf(path).endsAt()).isEqualTo("2027-01-02T01:00:00Z");

        // 9시 55분에 12시까지로 연장: 예전에 읽은 끝(10시)이 지난 뒤에 받아도 고쳐진다
        site.put(path, body("[점검 시간] 2027-01-02(토) 06:00 ~ 12:00"));
        now = Instant.parse("2027-01-02T01:15:00Z");
        service.tick();
        assertThat(maintenanceOf(path).endsAt()).isEqualTo("2027-01-02T03:00:00Z");

        // 본문을 못 받으면 알던 시각을 두고, 30분을 기다리지 않고 다시 받는다
        String post = site.remove(path);
        now = Instant.parse("2027-01-02T01:46:00Z");
        service.tick();
        assertThat(maintenanceOf(path).endsAt()).isEqualTo("2027-01-02T03:00:00Z");
        assertThat(service.news().stale()).isTrue();
        site.put(path, post);
        service.tick();
        assertThat(service.news().stale()).isFalse();
    }

    @Test
    void noticesThatTheMaintenanceIsOverAreNotMaintenance() {
        site.computeIfPresent(LostArkNewsService.MAINTENANCE, (path, html) -> html.replace("12월 30일(수) 정기 점검 안내", "12월 30일(수) 정기 점검 완료 안내"));
        service.tick();
        assertThat(service.news().maintenance()).isNotEmpty().noneMatch(one -> one.title().contains("완료"));
    }

    private LostArkNews.Maintenance maintenanceOf(String path) {
        return service.news().maintenance().stream().filter(one -> one.id().equals(path)).findFirst().orElseThrow();
    }

    @Test
    void listsNoticesNewestFirstWithoutOldPinnedOnes() {
        service.tick();
        List<LostArkNews.Notice> notices = service.news().notices();
        assertThat(notices).hasSize(LostArkNewsService.SHOWN_NOTICES);
        assertThat(notices).isSortedAccordingTo((a, b) -> b.postedAt().compareTo(a.postedAt()));
        assertThat(notices).extracting(LostArkNews.Notice::title).contains("알려진 이슈를 안내해 드립니다. (12/31 수정)", "12월 30일(수) 업데이트 내역 안내 (내용 추가)")
                .noneMatch(title -> title.contains("악성코드"));
        assertThat(notices).extracting(LostArkNews.Notice::url).allMatch(url -> url.matches("https://lostark\\.game\\.onstove\\.com/News/Notice/Views/\\d+"))
                .doesNotHaveDuplicates();
    }

    @Test
    void keepsTheOldListWhileTheSiteIsDown() {
        service.tick();
        Map<String, String> up = Map.copyOf(site);
        site.clear();
        now = NOW.plus(Duration.ofMinutes(31));
        service.tick();
        assertThat(service.news().events()).hasSize(9);
        assertThat(service.news().stale()).isTrue();
        assertThat(service.news().checkedAt()).isEqualTo(NOW);

        // 한 쪽만 못 받아도 이벤트 목록은 바꾸지 않는다
        site.putAll(up);
        site.remove("/News/Event/Now?page=2");
        service.tick();
        assertThat(service.news().events()).hasSize(9);
        assertThat(service.news().stale()).isTrue();

        // 못 받은 동안에는 30분을 기다리지 않고 다시 받는다
        site.putAll(up);
        service.tick();
        assertThat(service.news().stale()).isFalse();
        asked.clear();
        service.tick();
        assertThat(asked).isEmpty();
    }

    @Test
    void endedEventsDisappearBetweenChecks() {
        service.tick();
        now = Instant.parse("2027-01-03T21:00:00Z");
        assertThat(service.news().events()).extracting(LostArkNews.Event::title).doesNotContain("크리스마스&신년 핫타임").contains("로스트아크 <신들의 전쟁> 사전등록");
    }

    @Test
    void nothingIsAskedWhenOff() {
        LostArkNewsService off = new LostArkNewsService(RestClient.create(), new LostArkProperties(false, null, null, null, null));
        off.tick();
        assertThat(off.news().checkedAt()).isNull();
        assertThat(off.news().stale()).isFalse();
    }

    @Test
    void oddPagesAreNotReadAsAnEmptyList() {
        assertThat(LostArkPages.events(null)).isNull();
        assertThat(LostArkPages.events("<html>점검 중입니다</html>")).isNull();
        assertThat(LostArkPages.events("<div class=\"list list--event\"><ul><li class=\"\"><a href=\"/x\">모양이 다름</a></li></ul></div>")).isNull();
        assertThat(LostArkPages.events(page("events-3.html"))).isEmpty();
        assertThat(LostArkPages.notices(page("events-1.html"))).isNull();
        // 바깥 주소와 스크립트 주소는 받지 않는다
        String row = "<div class=\"list list--event\"><ul><li class=\"\"><a href=\"%s\"><span class=\"list__title\">제목</span></a></li></ul></div>";
        for (String href : List.of("https://evil.example/News/Event", "javascript:alert(1)", "//evil.example/News/x", "/News/../admin?x")) {
            assertThat(LostArkPages.events(row.formatted(href))).as(href).isNull();
        }
        assertThat(LostArkPages.events(row.formatted("https://lostark.game.onstove.com/News/Notice/Views/1?page=2"))).singleElement()
                .satisfies(item -> assertThat(item.event().url()).isEqualTo("https://lostark.game.onstove.com/News/Notice/Views/1"));
    }

    @Test
    void maintenanceTimes() {
        assertThat(times("[점검 시간]</strong></p><p>2026-12-23(수) 03:00 ~ 2026-12-23(수) 12:00 (9시간)")).containsExactly(
                Instant.parse("2026-12-22T18:00:00Z"), Instant.parse("2026-12-23T03:00:00Z"));
        assertThat(times("[점검 시간] 2026-12-23(수) 06:00 ~ 10:00")).containsExactly(Instant.parse("2026-12-22T21:00:00Z"), Instant.parse("2026-12-23T01:00:00Z"));
        assertThat(times("[점검 시간] 2026-12-23(수) 22:00 ~ 2026-12-23(수) 24:00")).containsExactly(
                Instant.parse("2026-12-23T13:00:00Z"), Instant.parse("2026-12-23T15:00:00Z"));
        assertThat(times("[점검 시간] 2026-13-40(수) 06:00 ~ 10:00")).isNull();
        assertThat(times("[점검 시간] 2026-12-23(수) 10:00 ~ 06:00")).isNull();
        assertThat(times("점검 시간은 추후 안내해 드리겠습니다.")).isNull();
    }

    private static Instant[] times(String body) {
        return LostArkPages.maintenance(body(body));
    }

    private static String body(String text) {
        return "<div class=\"fr-view\"><p>" + text + "</p></div>";
    }
}
