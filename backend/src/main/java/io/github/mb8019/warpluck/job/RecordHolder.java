package io.github.mb8019.warpluck.job;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import io.github.mb8019.warpluck.gacha.GachaRecord;

/**
 * "UID로 저장"을 누를 때 다시 받지 않도록 작업이 받아 온 기록을 잠시 들고 있는다.
 * 전체 기록 수가 한도를 넘으면 가장 먼저 끝난 작업의 기록부터 버린다 (방금 끝난 작업은 남는다).
 */
final class RecordHolder {

    private record Entry(List<GachaRecord> records, Instant storedAt) {
    }

    private final Map<String, Entry> entries = new LinkedHashMap<>();
    private final long maxRecords;
    private final Duration ttl;
    private final Clock clock;
    private long total;

    RecordHolder(long maxRecords, Duration ttl, Clock clock) {
        this.maxRecords = maxRecords;
        this.ttl = ttl;
        this.clock = clock;
    }

    synchronized void put(String id, List<GachaRecord> records) {
        remove(id);
        entries.put(id, new Entry(List.copyOf(records), clock.instant()));
        total += records.size();
        Iterator<Map.Entry<String, Entry>> oldest = entries.entrySet().iterator();
        while (oldest.hasNext()) {
            Map.Entry<String, Entry> entry = oldest.next();
            if (entry.getKey().equals(id) || total <= maxRecords && !expired(entry.getValue())) {
                break;
            }
            total -= entry.getValue().records().size();
            oldest.remove();
        }
    }

    synchronized Optional<List<GachaRecord>> get(String id) {
        Entry entry = entries.get(id);
        if (entry == null) {
            return Optional.empty();
        }
        if (expired(entry)) {
            remove(id);
            return Optional.empty();
        }
        return Optional.of(entry.records());
    }

    synchronized boolean contains(String id) {
        return get(id).isPresent();
    }

    synchronized void remove(String id) {
        Entry removed = entries.remove(id);
        if (removed != null) {
            total -= removed.records().size();
        }
    }

    synchronized long totalRecords() {
        return total;
    }

    private boolean expired(Entry entry) {
        return entry.storedAt().plus(ttl).isBefore(clock.instant());
    }
}
