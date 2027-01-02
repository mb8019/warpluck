package io.github.mb8019.warpluck.lostark;

import java.time.Instant;
import java.util.List;

/**
 * 로스트아크 소식 화면에 보여 줄 것 (공식 홈페이지의 이벤트·공지 목록에서)
 *
 * @param events      진행 중 이벤트 (끝나는 때가 가까운 것 먼저, 끝나는 때를 모르는 것은 뒤)
 * @param shop        진행 중인 상점 판매 (순서는 이벤트와 같다)
 * @param maintenance 점검 안내 (최신 먼저)
 * @param notices     공지 (최신 먼저)
 * @param checkedAt   마지막으로 받은 때 (아직 못 받았으면 null)
 * @param stale       마지막 확인 때 한 목록이라도 받지 못해서 예전 것을 보여 주는 중인지
 */
public record LostArkNews(List<Event> events, List<Event> shop, List<Maintenance> maintenance, List<Notice> notices, Instant checkedAt, boolean stale) {

    /**
     * @param id     공식 홈페이지의 주소 (겹치지 않는다)
     * @param endsAt 끝나는 때. "별도 안내 시까지"이거나 적혀 있지 않으면 null
     * @param extra  기간과 따로 적힌 것 (보상 수령 기간, 쿠폰 확인 기간 등)
     */
    public record Event(String id, String title, String url, Instant startsAt, Instant endsAt, List<Extra> extra) {
    }

    /** 이벤트 기간과 따로 적힌 기간: "보상 수령 기간 … ~ 01.27 06:00" */
    public record Extra(String label, Instant endsAt) {
    }

    /** @param startsAt 공지 본문의 점검 시간 (못 읽었으면 둘 다 null) */
    public record Maintenance(String id, String title, String url, Instant postedAt, Instant startsAt, Instant endsAt) {
    }

    public record Notice(String id, String title, String url, Instant postedAt) {
    }
}
