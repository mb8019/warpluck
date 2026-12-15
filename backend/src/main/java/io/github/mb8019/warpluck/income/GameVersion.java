package io.github.mb8019.warpluck.income;

import java.time.Instant;
import java.util.List;

/**
 * 게임 버전 하나 (공식 버전 업데이트 안내에서 읽은 것). 버전 재화 계산이 쓴다.
 *
 * @param number       3.8 → 308
 * @param label        "3.8"
 * @param name         버전 이름 (못 읽었으면 빈 글)
 * @param startsAt     업데이트 점검이 시작하는 때
 * @param endsAt       버전이 끝나는 때 = 다음 버전 점검이 시작하는 때 (모르면 null)
 * @param estimatedEnd 끝나는 때가 공지에 딱 적힌 것이 아니라 어림인지
 * @param rewards      공지에 글로 적힌 보상 (점검 보상, 문제 수정 보상)
 */
public record GameVersion(int number, String label, String name, Instant startsAt, Instant endsAt, boolean estimatedEnd, List<Reward> rewards) {

    /** 공지에 적힌 보상 한 줄 ("점검 보상", 300) */
    public record Reward(String label, int amount) {
    }

    public GameVersion withEnd(Instant end, boolean estimated) {
        return new GameVersion(number, label, name, startsAt, end, estimated, rewards);
    }
}
