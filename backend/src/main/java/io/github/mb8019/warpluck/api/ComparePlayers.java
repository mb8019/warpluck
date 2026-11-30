package io.github.mb8019.warpluck.api;

import java.time.Instant;
import java.util.List;

/** 운 비교 목록에 올린 계정들 (최근에 저장한 것부터) */
public record ComparePlayers(List<Entry> players) {

    /**
     * @param key       비교를 청할 때 UID 대신 쓰는 무작위 이름
     * @param uid       가린 UID (예: 81****678)
     * @param memo      저장한 사람이 적은 메모 (없으면 null)
     * @param updatedAt 마지막으로 기록을 저장한 때
     * @param createdAt 처음 저장한(등록한) 때. 이것을 적기 전에 저장한 계정이면 null
     */
    public record Entry(String key, String uid, String memo, Instant updatedAt, Instant createdAt) {
    }
}
