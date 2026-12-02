package io.github.mb8019.warpluck.maplestory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class NexonNoticesTest {

    @Test
    void readsTheEventListInTheDocumentedShape() {
        String body = """
                {"event_notice":[
                 {"title":"썬데이 메이플","url":"https://maplestory.nexon.com/News/Event/1421","notice_id":1421,"date":"2026-11-27T10:00+09:00",
                  "date_event_start":"2026-11-29T00:00+09:00","date_event_end":"2026-11-29T23:59+09:00"},
                 {"title":"  메이플스토리X\\u200b 블루 아카이브  ","url":"https://maplestory.nexon.com/News/Event/1416","notice_id":1416,
                  "date":"2026-11-19T10:00:30+09:00","date_event_start":"2026-11-19T10:00+09:00","date_event_end":"2026-12-16T23:59+09:00"}]}""";
        List<NexonNotices.Post> posts = NexonNotices.list(JsonMapper.shared().readTree(body), "event_notice");
        assertThat(posts).hasSize(2);
        assertThat(posts.get(0)).isEqualTo(new NexonNotices.Post(1421, "썬데이 메이플", "https://maplestory.nexon.com/News/Event/1421",
                Instant.parse("2026-11-27T01:00:00Z"), Instant.parse("2026-11-28T15:00:00Z"), Instant.parse("2026-11-29T14:59:00Z")));
        // 눈에 안 보이는 글자와 앞뒤 빈칸은 뺀다. 초가 붙은 날짜도 읽는다
        assertThat(posts.get(1).title()).isEqualTo("메이플스토리X 블루 아카이브");
        assertThat(posts.get(1).postedAt()).isEqualTo(Instant.parse("2026-11-19T01:00:30Z"));
    }

    @Test
    void skipsBrokenItemsAndKeepsOnlyOfficialLinks() {
        String body = """
                {"notice":[
                 {"title":"번호가 글자","url":"https://maplestory.nexon.com/News/Notice/1","notice_id":"x","date":"2026-12-01T00:00+09:00"},
                 {"title":"","url":"https://maplestory.nexon.com/News/Notice/2","notice_id":2,"date":"2026-12-01T00:00+09:00"},
                 {"title":"날짜가 이상함","url":"https://maplestory.nexon.com/News/Notice/3","notice_id":3,"date":"어제"},
                 {"title":"다른 곳 링크","url":"https://evil.example/x","notice_id":4,"date":"2026-12-01T00:00+09:00"},
                 {"title":"자바스크립트 링크","url":"javascript:alert(1)","notice_id":5,"date":"2026-12-01T00:00+09:00"},
                 {"title":"같은 번호","url":"https://maplestory.nexon.com/News/Notice/4","notice_id":4,"date":"2026-12-01T00:00+09:00"},
                 null, 7, "글",
                 {"title":"%s","url":"https://maplestory.nexon.com/News/Notice/All/150550","notice_id":150550,"date":"2026-12-01T00:00+09:00"}]}"""
                .formatted("가".repeat(300));
        List<NexonNotices.Post> posts = NexonNotices.list(JsonMapper.shared().readTree(body), "notice");
        assertThat(posts).extracting(NexonNotices.Post::id).containsExactly(4L, 5L, 150550L);
        assertThat(posts.get(0).url()).isEqualTo(NexonNotices.SITE);
        assertThat(posts.get(1).url()).isEqualTo(NexonNotices.SITE);
        assertThat(posts.get(2).url()).isEqualTo("https://maplestory.nexon.com/News/Notice/All/150550");
        assertThat(posts.get(2).title()).hasSize(NexonNotices.MAX_TITLE + 1).endsWith("…");
        assertThat(posts.get(2).startsAt()).isNull();
    }

    @Test
    void readsIdsWrittenAsTextAndDatesWithoutAnOffsetAsKoreanTime() {
        String body = "{\"notice\":[{\"title\":\"공지\",\"url\":\"http://maplestory.nexon.com/x\",\"notice_id\":\"150550\",\"date\":\"2026-12-01T10:30\"}]}";
        List<NexonNotices.Post> posts = NexonNotices.list(JsonMapper.shared().readTree(body), "notice", NexonNotices.EVENT_SITE);
        assertThat(posts).hasSize(1);
        assertThat(posts.get(0).id()).isEqualTo(150550L);
        assertThat(posts.get(0).postedAt()).isEqualTo(Instant.parse("2026-12-01T01:30:00Z"));
        // http 주소는 받지 않고, 이벤트 목록이면 이벤트 쪽으로 돌린다
        assertThat(posts.get(0).url()).isEqualTo(NexonNotices.EVENT_SITE);
        // 줄은 있는데 하나도 읽지 못하면 받지 못한 것이다
        assertThatThrownBy(() -> NexonNotices.list(JsonMapper.shared().readTree("{\"notice\":[{\"title\":\"x\",\"notice_id\":1,\"date\":\"어제\"}]}"), "notice"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(NexonNotices.list(JsonMapper.shared().readTree("{\"notice\":[]}"), "notice")).isEmpty();
    }

    @Test
    void refusesAnAnswerWithoutTheList() {
        assertThatThrownBy(() -> NexonNotices.list(JsonMapper.shared().readTree("{\"error\":{\"name\":\"OPENAPI00005\"}}"), "notice"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> NexonNotices.list(JsonMapper.shared().readTree("{\"notice\":\"x\"}"), "notice"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void tellsSundayMapleByItsExactTitle() {
        assertThat(NexonNotices.sunday("썬데이 메이플")).isEqualTo("sunday");
        assertThat(NexonNotices.sunday("스페셜 썬데이 메이플")).isEqualTo("special");
        assertThat(NexonNotices.sunday("(수정) 썬데이 메이플")).isEqualTo("sunday");
        assertThat(NexonNotices.sunday("(수정2) 스페셜 썬데이 메이플")).isEqualTo("special");
        assertThat(NexonNotices.sunday("(추가) 썬데이 메이플")).isEqualTo("sunday");
        assertThat(NexonNotices.sunday("[수정] 썬데이 메이플")).isEqualTo("sunday");
        assertThat(NexonNotices.sunday("（수정）썬데이 메이플")).isEqualTo("sunday");
        assertThat(NexonNotices.sunday("(수정)(수정2) 스페셜 썬데이 메이플")).isEqualTo("special");
        assertThat(NexonNotices.sunday("썬데이 메이플 보상 안내")).isNull();
        assertThat(NexonNotices.sunday("VIP 사우나")).isNull();
    }

    /** 2026년 11월 29일 공지의 본문 모양 (그림 한 장 + 그 위에 겹친 보이지 않는 글 + 가이드 링크) */
    private static final String WITH_TEXT = """
            <div class="new_board_con"><style>.b_srch{opacity:0;color:transparent;}</style>
            <div class="gen_container" style="position: relative; width: 876px;">
            <img src="https://lwi.nexon.com/maplestory/2026/1122_sundaymaple/261129_2ALKD30DJFG.png" alt="" style="display: block;" />
            <p class="b_srch" style="position: absolute; top: 14.66%; left: 45.21%;">썬데이 메이플</p>
            <p class="b_srch" style="position: absolute; top: 36.73%;">이벤트 기간</p>
            <p class="b_srch" style="position: absolute; top: 59.47%; font-size: 30px;"> 주문의 흔적 강화 비용 50% 할인</p>
            <p class="b_srch" style="position: absolute; top: 71.01%;"> 사냥을 통해 획득할 수&nbsp;있는 <b>솔 에르다</b> 2배 증가</p>
            <p class="b_srch" style="position: absolute; top: 71.01%;"> 주문의 흔적 강화 비용 50% 할인</p>
            <a href="https://maplestory.nexon.com/Guide/N23GameInformation/Articles/412" title="게임정보 '스타포스 강화' 바로가기" target="_blank"></a>
            </div></div>""";

    @Test
    void readsBenefitLinesFromTheHiddenText() {
        assertThat(NexonNotices.benefits(WITH_TEXT)).containsExactly("주문의 흔적 강화 비용 50% 할인", "사냥을 통해 획득할 수 있는 솔 에르다 2배 증가");
        assertThat(NexonNotices.topic(WITH_TEXT)).isEqualTo("스타포스 강화");
    }

    @Test
    void anImageOnlyNoticeHasNoBenefitLines() {
        String imageOnly = """
                <div class="gen_container"><img src="https://lwi.nexon.com/maplestory/2026/0917_sundaymaple/261018_RVCKF3CJ30JST03B.png" alt="">
                <a href="https://maplestory.nexon.com/Guide/N23GameInformation/Articles/588" title="" target="_blank"></a></div>""";
        assertThat(NexonNotices.benefits(imageOnly)).isEmpty();
        assertThat(NexonNotices.topic(imageOnly)).isNull();
        String headingsOnly = "<p class=\"b_srch\" style=\"x\">스페셜 썬데이 메이플</p><p class=\"b_srch\" style=\"x\">이벤트 기간</p>";
        assertThat(NexonNotices.benefits(headingsOnly)).isEmpty();
        assertThat(NexonNotices.benefits(null)).isEmpty();
        assertThat(NexonNotices.benefits("")).isEmpty();
    }

    @Test
    void capsTheNumberAndLengthOfBenefitLines() {
        StringBuilder many = new StringBuilder();
        for (int i = 0; i < 40; i++) {
            many.append("<p class=\"b_srch\" style=\"top:1%\">혜택 ").append(i).append(' ').append("가".repeat(200)).append("</p>");
        }
        List<String> lines = NexonNotices.benefits(many.toString());
        assertThat(lines).hasSize(NexonNotices.MAX_BENEFITS);
        assertThat(lines).allSatisfy(line -> assertThat(line.length()).isLessThanOrEqualTo(NexonNotices.MAX_BENEFIT + 1));
        // 글에 든 태그는 글자로 남기지 않는다
        assertThat(NexonNotices.benefits("<p class=\"b_srch\" style=\"x\"><script>alert(1)</script>경험치 &lt;2배&gt; &amp; 드롭</p>"))
                .containsExactly("alert(1) 경험치 <2배> & 드롭");
        assertThat(NexonNotices.benefits("<p class=\"b_srch\" style=\"x\">메소&#44; 경험치&middot;드롭 &apos;2배&apos;</p>")).containsExactly("메소, 경험치·드롭 '2배'");
    }

    @Test
    void tellsGameMaintenanceFromOtherNotices() {
        assertThat(NexonNotices.maintenanceKind("[점검완료] 11/19(목) 전체 월드 채널 점검 (17:00~17:50)")).isEqualTo("maintenance");
        assertThat(NexonNotices.maintenanceKind("12/10(목) 전체 월드 채널 점검 (17:00~17:50)")).isEqualTo("maintenance");
        assertThat(NexonNotices.maintenanceKind("[패치완료] 10/22(목) ver1.2.420 클라이언트 패치(4:00~10:00)")).isEqualTo("maintenance");
        assertThat(NexonNotices.maintenanceKind("(수정)[점검완료] 3/20(금) 메이플 옥션 서버점검 (10:00~11:00)")).isEqualTo("maintenance");
        assertThat(NexonNotices.maintenanceKind("[패치완료] 11/24(화) ver1.2.421 마이너버전(4) 패치 (16:05 적용)")).isEqualTo("patch");
        assertThat(NexonNotices.maintenanceKind("(수정)[패치완료] 10/2(금)ver1.2.419 마이너버전(7) 패치(15:01 적용)")).isEqualTo("patch");
        assertThat(NexonNotices.maintenanceKind("[패치완료] 5/7(목) ver1.2.412 마이너(2) 패치 (11:20 적용)")).isEqualTo("patch");
        // 내용이 따로 적힌 점검, 정기점검, 긴급 패치, 꼬리표의 띄어쓰기·전각 글자
        assertThat(NexonNotices.maintenanceKind("[점검완료] 3/20(금) 월드 통합 파티 컨텐츠, 챔피언 레이드, 연무장 점검")).isEqualTo("maintenance");
        assertThat(NexonNotices.maintenanceKind("12/10(목) 정기점검 안내")).isEqualTo("maintenance");
        assertThat(NexonNotices.maintenanceKind("[점검완료] 12/3(목) 캐시샵 점검 (10:00~11:00)")).isEqualTo("maintenance");
        assertThat(NexonNotices.maintenanceKind("[점검완료] 전체 월드 채널 점검 및 결제 오류 수정")).isEqualTo("maintenance");
        assertThat(NexonNotices.maintenanceKind("[패치완료] 12/10(목) 긴급 패치 (15:00 적용)")).isEqualTo("patch");
        assertThat(NexonNotices.maintenanceKind("12/10(목) 무중단 패치 안내")).isEqualTo("patch");
        assertThat(NexonNotices.maintenanceKind("[점검 완료] 11/19(목) 전체 월드 채널 점검")).isEqualTo("maintenance");
        assertThat(NexonNotices.done("[점검 완료] 11/19(목) 전체 월드 채널 점검")).isTrue();
        assertThat(NexonNotices.done("［점검완료］ 11/19(목) 전체 월드 채널 점검")).isTrue();
        // 점검 보상 안내, 테스트월드 점검, 날짜도 꼬리표도 없는 글은 뺀다
        assertThat(NexonNotices.maintenanceKind("12/3(목) 채널 점검 보상 안내")).isNull();
        assertThat(NexonNotices.maintenanceKind("12/3(목) 테스트월드 점검 안내")).isNull();
        assertThat(NexonNotices.maintenanceKind("점검 중 발생한 오류 안내")).isNull();
        // 결제·홈페이지 점검과 그 밖의 공지는 게임 점검이 아니다
        assertThat(NexonNotices.maintenanceKind("12/3(목) 넥슨 정기점검 안내")).isNull();
        assertThat(NexonNotices.maintenanceKind("(수정)11/26(목) 넥슨 정기점검 안내")).isNull();
        assertThat(NexonNotices.maintenanceKind("11/26(목) 컬쳐랜드 결제서비스 점검 안내")).isNull();
        assertThat(NexonNotices.maintenanceKind("(수정)[점검완료] 11/19(목) 메이플스토리 홈페이지 점검 안내(03:00~10:00)")).isNull();
        assertThat(NexonNotices.maintenanceKind("11/5(목) 운영정책 위반 단속 결과 및 클린 캠페인 결과 발표")).isNull();
        assertThat(NexonNotices.maintenanceKind("[종료] 테스트월드 운영기간 안내(2026.11.12~2026.11.19)")).isNull();
        assertThat(NexonNotices.done("[점검완료] 11/19(목) 전체 월드 채널 점검 (17:00~17:50)")).isTrue();
        assertThat(NexonNotices.done("(수정)[패치완료] 10/2(금)ver1.2.419 마이너버전(7) 패치(15:01 적용)")).isTrue();
        assertThat(NexonNotices.done("12/10(목) 전체 월드 채널 점검 (17:00~17:50)")).isFalse();
    }
}
