package io.github.mb8019.warpluck.party;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.Map;

/**
 * 어느 게임의 지금이 어느 주, 어느 달인지 (한국 시간). 메이플스토리는 목요일 0시, 로스트아크는 수요일 오전 5시,
 * 정해 두지 않은 게임은 금요일 0시에 주가 바뀐다. 달은 모두 1일 0시에 바뀐다 (메이플스토리의 월간 보스).
 *
 * @param week     이번 주의 첫날 (주가 바뀌는 요일의 날짜)
 * @param month    이번 달의 첫날
 * @param weekEnds 다음에 주가 바뀌는 때
 */
public record PartyCycle(LocalDate week, LocalDate month, Instant weekEnds) {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    /** 주가 바뀌는 요일과 시 */
    private record Reset(DayOfWeek day, int hour) {
    }

    private static final Reset OTHERS = new Reset(DayOfWeek.FRIDAY, 0);
    private static final Map<String, Reset> RESETS = Map.of(
            "maplestory", new Reset(DayOfWeek.THURSDAY, 0),
            "lostark", new Reset(DayOfWeek.WEDNESDAY, 5));

    public static PartyCycle at(Instant now, String game) {
        Reset reset = RESETS.getOrDefault(game, OTHERS);
        ZonedDateTime korea = now.atZone(KST);
        LocalDate week = korea.minusHours(reset.hour()).toLocalDate().with(TemporalAdjusters.previousOrSame(reset.day()));
        return new PartyCycle(week, korea.toLocalDate().withDayOfMonth(1), week.plusWeeks(1).atTime(reset.hour(), 0).atZone(KST).toInstant());
    }

    public LocalDate of(String period) {
        return PartyStore.MONTH.equals(period) ? month : week;
    }

    public Instant monthEnds() {
        return month.plusMonths(1).atStartOfDay(KST).toInstant();
    }
}
