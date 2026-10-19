package io.github.mb8019.warpluck.gacha;

import java.util.Comparator;

/** 뽑기 1회 기록 */
public record GachaRecord(
        String id,
        String uid,
        String gachaType,
        String gachaId,
        String itemId,
        String name,
        String itemType,
        int rank,
        String time) {

    /** id는 시간순으로 증가하는 숫자 문자열이다. 10연차는 time이 같아서 id로 정렬해야 순서가 맞다. */
    public static final Comparator<GachaRecord> CHRONOLOGICAL =
            Comparator.comparingInt((GachaRecord record) -> record.id().length()).thenComparing(GachaRecord::id);
}
