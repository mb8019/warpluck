package io.github.mb8019.warpluck.job;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import io.github.mb8019.warpluck.TestFixtures;
import io.github.mb8019.warpluck.gacha.GachaRecord;

class RecordHolderTest {

    @Test
    void evictsTheOldestJobFirstAndKeepsTheOneJustFinished() {
        RecordHolder holder = new RecordHolder(100, Duration.ofMinutes(30), Clock.systemUTC());
        holder.put("old", records(60));
        holder.put("middle", records(30));
        holder.put("new", records(50));

        assertThat(holder.contains("old")).isFalse();
        assertThat(holder.contains("middle")).isTrue();
        assertThat(holder.contains("new")).isTrue();
        assertThat(holder.totalRecords()).isEqualTo(80);
    }

    @Test
    void keepsAJobBiggerThanTheLimitRatherThanDroppingIt() {
        RecordHolder holder = new RecordHolder(100, Duration.ofMinutes(30), Clock.systemUTC());
        holder.put("small", records(10));
        holder.put("huge", records(150));

        assertThat(holder.contains("huge")).isTrue();
        assertThat(holder.contains("small")).isFalse();
    }

    @Test
    void expiresAfterTheSaveWindow() {
        MutableClock clock = new MutableClock();
        RecordHolder holder = new RecordHolder(100, Duration.ofMinutes(30), clock);
        holder.put("job", records(5));

        clock.now = clock.now.plus(Duration.ofMinutes(31));

        assertThat(holder.get("job")).isEmpty();
        assertThat(holder.totalRecords()).isZero();
    }

    private static List<GachaRecord> records(int count) {
        List<GachaRecord> records = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            records.add(TestFixtures.pull(i, "11", "20000", 3));
        }
        return records;
    }

    private static final class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-10-01T00:00:00Z");

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
