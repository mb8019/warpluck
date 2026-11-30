package io.github.mb8019.warpluck.store;

import java.time.Instant;

/**
 * 운 비교 목록에 올린 계정 하나.
 *
 * @param key       목록에서 이 계정을 가리키는 무작위 이름
 * @param uid       UID 전체 (서버 안에서만 쓴다. 밖으로 내보낼 때는 가린다)
 * @param memo      메모 (없으면 null)
 * @param updatedAt 마지막으로 기록을 저장한 때
 * @param createdAt 처음 저장한(등록한) 때. 이것을 적기 전에 저장한 계정이면 null
 */
public record ListedPlayer(String key, String uid, String memo, Instant updatedAt, Instant createdAt) {
}
