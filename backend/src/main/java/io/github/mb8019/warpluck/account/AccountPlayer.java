package io.github.mb8019.warpluck.account;

import java.time.Instant;

/**
 * 계정에 넣어 둔 UID. 계정 주인에게만 보여 주므로 UID를 가리지 않는다 (기록 URL로 직접 불러와 저장한 사람이다)
 *
 * @param memo      운 비교 목록에 적어 둔 메모 (없으면 null)
 * @param updatedAt 마지막으로 저장한 때
 * @param records   저장된 기록 수
 */
public record AccountPlayer(String game, String uid, String memo, Instant updatedAt, int records) {
}
