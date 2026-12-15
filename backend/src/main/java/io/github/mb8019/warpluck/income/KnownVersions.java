package io.github.mb8019.warpluck.income;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.function.IntUnaryOperator;

/**
 * 공지에서 받아 둔 최근 버전.
 *
 * @param versions  최근 버전 (새것 먼저. 지난 버전의 끝은 다음 버전의 시작)
 * @param checkedAt 마지막으로 받은 때 (아직 못 받았으면 null)
 * @param stale     최근 확인에 실패해서 예전에 받은 것을 보여 주는 중인지
 */
public record KnownVersions(List<GameVersion> versions, Instant checkedAt, boolean stale) {

    /** 공지에 적힌 끝이 지난 뒤 새 버전 공지를 기다려 주는 시간 */
    static final Duration NOTICE_DELAY = Duration.ofHours(12);

    /**
     * 화면에 보여 줄 버전의 흐름.
     *
     * @param next   아직 열리지 않은 다음 버전 (어림)
     * @param newest 가장 새 버전 (끝을 모르면 어림해서 채운 것)
     * @param past   그 앞의 버전 (끝을 아는 것만)
     */
    record Timeline(GameVersion next, GameVersion newest, List<GameVersion> past) {
    }

    /**
     * 가장 새 버전의 끝을 채우고(모르면 usual로 어림) 다음 버전을 하나 붙인다. 받은 것이 없으면 null.
     * 끝날 때가 지나도록 다음 버전 공지가 없으면 아직 그 버전인 것이다: 공지에 적힌 끝이면 반나절(점검 뒤에 공지가 올라온다)을 기다린 뒤,
     * 어림한 끝이면 바로 한 주씩 미룬다.
     *
     * @param following 다음 버전의 번호 (308 → 400)
     */
    Timeline timeline(Instant now, Duration usual, IntUnaryOperator following) {
        if (versions.isEmpty()) {
            return null;
        }
        GameVersion newest = versions.get(0);
        boolean estimatedEnd = newest.endsAt() == null || newest.estimatedEnd();
        Instant end = newest.endsAt() != null ? newest.endsAt() : newest.startsAt().plus(usual);
        Instant grace = estimatedEnd ? end : end.plus(NOTICE_DELAY);
        if (!grace.isAfter(now)) {
            estimatedEnd = true;
            while (!end.isAfter(now)) {
                end = end.plus(Duration.ofDays(7));
            }
        }
        int number = following.applyAsInt(newest.number());
        GameVersion next = new GameVersion(number, number / 100 + "." + number % 100, "", end, end.plus(usual), true, List.of());
        return new Timeline(next, newest.withEnd(end, estimatedEnd),
                versions.subList(1, versions.size()).stream().filter(version -> version.endsAt() != null).toList());
    }
}
