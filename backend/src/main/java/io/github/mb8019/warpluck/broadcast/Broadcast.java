package io.github.mb8019.warpluck.broadcast;

import java.time.Instant;

/**
 * 특별방송 하나.
 *
 * @param id        같은 방송을 알아보는 값 (예: genshin-7.2, bluearchive-kr-3568646-1). 디스코드 알림을 한 번만 보내는 데 쓴다 (40자 안)
 * @param game      게임 (genshin, starrail, zzz, bluearchive)
 * @param region    블루 아카이브 서버 (kr 한섭, jp 일섭). 다른 게임은 null
 * @param title     방송 이름 (예: 7.2 버전 특별 방송)
 * @param startsAt  시작 시각. 공지에서 읽지 못했거나 연기돼서 모르면 null
 * @param watchUrl  보러 가는 곳 (공지에 적힌 유튜브·트위치 주소, 없으면 공식 채널)
 * @param noticeUrl 공지
 * @param postedAt  공지를 올린 때
 */
public record Broadcast(String id, String game, String region, String title, Instant startsAt, String watchUrl, String noticeUrl,
        Instant postedAt) {
}
