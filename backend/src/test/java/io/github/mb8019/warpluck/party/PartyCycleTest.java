package io.github.mb8019.warpluck.party;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;

class PartyCycleTest {

    /** 그 순간에 주가 바뀌고(1초 전까지는 앞 주), 다음은 꼭 한 주 뒤다 */
    private static void turns(String game, String instant, LocalDate first) {
        Instant at = Instant.parse(instant);
        PartyCycle before = PartyCycle.at(at.minusSeconds(1), game);
        PartyCycle after = PartyCycle.at(at, game);
        assertThat(before.week()).as(game).isEqualTo(first.minusWeeks(1));
        assertThat(before.weekEnds()).isEqualTo(at);
        assertThat(after.week()).isEqualTo(first);
        assertThat(after.weekEnds()).isEqualTo(at.plus(Duration.ofDays(7)));
        assertThat(after.of("week")).isEqualTo(first);
    }

    @Test
    void theWeekTurnsAtTheTimeOfEachGameInKorea() {
        // 2027-01-06은 수요일. 한국 시간은 9시간 빠르다
        turns("lostark", "2027-01-05T20:00:00Z", LocalDate.of(2027, 1, 6));
        turns("maplestory", "2027-01-06T15:00:00Z", LocalDate.of(2027, 1, 7));
        turns("starrail", "2027-01-07T15:00:00Z", LocalDate.of(2027, 1, 8));
        turns("new", "2027-01-07T15:00:00Z", LocalDate.of(2027, 1, 8));
    }

    @Test
    void theMonthTurnsOnTheFirstInKorea() {
        for (String game : new String[] {"maplestory", "lostark", "zzz"}) {
            PartyCycle before = PartyCycle.at(Instant.parse("2026-12-31T14:59:59Z"), game);
            PartyCycle after = PartyCycle.at(Instant.parse("2026-12-31T15:00:00Z"), game);
            assertThat(before.month()).isEqualTo(LocalDate.of(2026, 12, 1));
            assertThat(before.monthEnds()).isEqualTo(Instant.parse("2026-12-31T15:00:00Z"));
            assertThat(after.month()).isEqualTo(LocalDate.of(2027, 1, 1));
            assertThat(after.of("month")).isEqualTo(after.month());
        }
    }
}
