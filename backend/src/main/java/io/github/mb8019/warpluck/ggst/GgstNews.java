package io.github.mb8019.warpluck.ggst;

import java.time.Instant;
import java.util.List;

/**
 * 길티기어 -Strive- 새소식 (스팀 공식 공지, 최신 먼저)
 *
 * @param announcements 공지
 * @param checkedAt     마지막으로 받은 때 (아직 못 받았으면 null)
 * @param stale         최근 확인에 실패해서 예전에 받은 것을 보여 주는 중인지
 */
public record GgstNews(List<Announcement> announcements, Instant checkedAt, boolean stale) {

    /**
     * 공지 하나
     *
     * @param kind    patch(패치·업데이트), character(새 캐릭터), event(이벤트·랭크 매치 시즌·설문), issue(점검·알려진 문제), video(트레일러), column(개발 칼럼), notice
     * @param summary 본문 앞부분 (영어 원문, 없으면 null)
     * @param image   공지 첫 이미지 (없으면 null)
     */
    public record Announcement(String id, String title, String kind, Instant publishedAt, String url, String summary, String image) {
    }
}
