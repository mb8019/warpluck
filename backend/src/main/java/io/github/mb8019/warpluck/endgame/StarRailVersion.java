package io.github.mb8019.warpluck.endgame;

import java.time.Instant;
import java.util.List;

/**
 * 스타레일 버전 하나 (공식 버전 업데이트 안내에서 읽은 것). 버전 재화 계산이 쓴다.
 *
 * @param number       4.7 → 407
 * @param label        "4.7"
 * @param name         "지금, 뭇별을 웃음으로" (못 읽었으면 빈 글)
 * @param startsAt     업데이트 점검이 시작하는 때 (공지에 없으면 공지가 올라온 때)
 * @param endsAt       버전이 끝나는 때 = 다음 버전 점검이 시작하는 때 (공지에 없으면 null)
 * @param rewards      공지에 글로 적힌 보상 (서버 점검 보상, 문제수정 보상)
 * @param loginTickets 출석체크로 받는 별의 궤도 전용티켓 수 (공지에 없으면 0)
 */
public record StarRailVersion(int number, String label, String name, Instant startsAt, Instant endsAt, List<Reward> rewards, int loginTickets) {

    /** 공지에 적힌 보상 한 줄 ("서버 점검 보상", 성옥 300) */
    public record Reward(String label, int jade) {
    }

    public StarRailVersion withEnd(Instant end) {
        return new StarRailVersion(number, label, name, startsAt, end, rewards, loginTickets);
    }
}
