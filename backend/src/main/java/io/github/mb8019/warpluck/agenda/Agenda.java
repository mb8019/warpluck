package io.github.mb8019.warpluck.agenda;

import java.time.Instant;
import java.util.List;

/**
 * "오늘 한눈에": 여러 게임의 다가오는 마감·시작을 한 목록으로 (시각 순).
 *
 * @param items       지금부터 앞으로의 일정 (지난 것은 없다. 방송은 시작하고 2시간 동안 남는다)
 * @param generatedAt 만든 때
 */
public record Agenda(List<Item> items, Instant generatedAt) {

    /**
     * 일정 하나
     *
     * @param id        다른 일정과 겹치지 않는 번호 (화면의 열쇠)
     * @param game      genshin, starrail, zzz, wuwa, bluearchive, limbus, eternalreturn, silverpalace, trickcal, lostark
     * @param kind      code-end(코드·쿠폰 마감), reward-end(우편 보상 마감), broadcast(특별방송 시작),
     *                  pickup-start·pickup-end(블루 아카이브 모집), raid-start·raid-end(총력전·대결전),
     *                  endgame-end(스타레일 고난이도 콘텐츠 기수 끝), schedule(림버스 일정), event-end(이벤트 마감), maintenance(점검 시작)
     * @param title     한 줄 이름 (코드, 방송 제목, 학생 이름 등)
     * @param detail    덧붙이는 글 (보상, 이벤트 이름 등). 없으면 null
     * @param at        일어나는 때
     * @param dateOnly  날짜만 아는 일정 (at은 그날 한국 시간 0시)
     * @param tentative 한국 공지가 아직 없는 예상 일정
     * @param page      사이트에서 이 일정을 보는 화면 (codes, broadcasts, futures, luck, checklist)
     * @param url       바깥 링크 (방송 주소, 공지). 없으면 null
     */
    public record Item(String id, String game, String kind, String title, String detail, Instant at, boolean dateOnly, boolean tentative,
            String page, String url) {
    }
}
