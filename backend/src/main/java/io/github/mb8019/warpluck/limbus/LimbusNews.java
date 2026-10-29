package io.github.mb8019.warpluck.limbus;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * 림버스 컴퍼니 소식 화면에 보여 줄 것
 *
 * @param announcements 스팀 공지 (최신 먼저)
 * @param videos        공식 유튜브의 림버스 영상 (최신 먼저, 같은 영상의 쇼츠는 뺀다)
 * @param schedule      다가오는(또는 진행 중인) 일정 (날짜순)
 * @param walpurgis     가장 최근 발푸르기스의 밤 (최근 공지에 없으면 null)
 * @param checkedAt     마지막으로 받은 때 (아직 못 받았으면 null)
 * @param stale         마지막 확인 때 한 곳이라도 받지 못해서 예전 것을 보여 주는 중인지
 */
public record LimbusNews(
        List<Announcement> announcements,
        List<Video> videos,
        List<Schedule> schedule,
        Walpurgis walpurgis,
        Instant checkedAt,
        boolean stale) {

    /**
     * 스팀 공지 하나
     *
     * @param kind  walpurgis, extraction(신규 인격·E.G.O), update, fix(수정·알려진 문제), event, video, notice
     * @param image 공지 첫 이미지 (없으면 null)
     */
    public record Announcement(String id, String title, String kind, Instant publishedAt, String url, String image) {
    }

    public record Video(String id, String title, String url, Instant publishedAt, String thumbnail) {
    }

    /**
     * 일정 하나 (한국 시간 날짜)
     *
     * @param until 끝나는 때를 아는 경우 (진행 중 표시용)
     * @param kind  identity, ego, extraction(종류를 모르는 신규 추출), walpurgis, update, season
     * @param names 인격·E.G.O 이름 ("[000] 오트쿠튀르::수선실 로쟈"처럼 등급 포함)
     */
    public record Schedule(LocalDate date, Instant until, String kind, String title, List<String> names, String url) {
    }

    /**
     * 발푸르기스의 밤
     *
     * @param number      회차 (모르면 null)
     * @param startDate   시작일 (한국 시간, 모르면 null). 끝나는 날은 공지 이미지에만 있어서 모른다
     * @param announcedAt 처음 공지된 때
     * @param url         스팀 공지 (기간·픽업이 이미지로 들어 있다)
     * @param image       그 공지의 첫 이미지
     * @param pv          PV 영상 주소
     * @param names       시작일에 나오는 신규 인격·E.G.O (유튜브 영상 설명에서)
     */
    public record Walpurgis(Integer number, LocalDate startDate, String title, Instant announcedAt, String url, String image, String pv,
            List<String> names) {
    }
}
