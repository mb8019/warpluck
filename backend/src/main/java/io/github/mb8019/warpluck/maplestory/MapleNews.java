package io.github.mb8019.warpluck.maplestory;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * 메이플스토리 소식 화면에 보여 줄 것 (넥슨 Open API의 공지 목록에서)
 *
 * @param available   받을 수 있는 상태인지 (서버에 API 키가 있는지). false면 나머지는 비어 있다
 * @param sunday      이번 썬데이 메이플 (진행 중 이벤트 목록에 없으면 null: 보통 금요일에 올라와 일요일 하루만 진행한다)
 * @param events      진행 중 이벤트 (끝나는 때가 가까운 것 먼저. 썬데이 메이플은 뺀다)
 * @param maintenance 게임 점검·패치 공지 (최신 먼저. 결제·홈페이지 점검은 뺀다)
 * @param updates     업데이트 안내 (최신 먼저)
 * @param checkedAt   마지막으로 받은 때 (아직 못 받았으면 null)
 * @param stale       마지막 확인 때 한 목록이라도 받지 못해서 예전 것을 보여 주는 중인지
 */
public record MapleNews(
        boolean available,
        Sunday sunday,
        List<Event> events,
        List<Notice> maintenance,
        List<Notice> updates,
        Instant checkedAt,
        boolean stale) {

    /**
     * 썬데이 메이플
     *
     * @param special  "스페셜 썬데이 메이플"인지
     * @param date     그 일요일 (한국 날짜)
     * @param benefits 공지에 글로 적힌 혜택 줄. 공지는 거의 그림이라 비어 있을 때가 많고, 있어도 전부가 아닐 수 있다
     * @param benefitsRead 공지 본문을 읽었는지 (false면 아직 못 읽은 것이라 혜택이 비어 있어도 "그림뿐"이라고 할 수 없다)
     * @param topic    공지가 이어 둔 게임 가이드의 이름 (예: 스타포스 강화). 없으면 null
     */
    public record Sunday(long id, String title, boolean special, LocalDate date, Instant startsAt, Instant endsAt, String url, List<String> benefits,
            boolean benefitsRead, String topic) {
    }

    public record Event(long id, String title, String url, Instant startsAt, Instant endsAt) {
    }

    /**
     * 공지 하나
     *
     * @param kind maintenance(점검·클라이언트 패치), patch(마이너 패치), update(업데이트 안내)
     * @param done 제목에 [점검완료]·[패치완료]가 붙었는지
     */
    public record Notice(long id, String title, String url, Instant postedAt, String kind, boolean done) {
    }

    static MapleNews unavailable() {
        return new MapleNews(false, null, List.of(), List.of(), List.of(), null, false);
    }
}
