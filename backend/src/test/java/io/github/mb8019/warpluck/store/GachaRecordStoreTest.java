package io.github.mb8019.warpluck.store;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import io.github.mb8019.warpluck.gacha.GachaRecord;
import io.github.mb8019.warpluck.game.Game;

@SpringBootTest(properties = {"warpluck.ai.api-key=", "warpluck.enka.enabled=false"})
class GachaRecordStoreTest {

    @Autowired
    private GachaRecordStore store;

    @Test
    void concurrentSavesOfTheSameUidStoreEachRecordOnce() throws Exception {
        String uid = "810000001";
        List<GachaRecord> records = range(uid, "11", 1, 300);
        List<Callable<SaveResult>> saves = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            saves.add(() -> store.save(Game.STAR_RAIL, uid, records, false));
        }

        int added = 0;
        try (ExecutorService executor = Executors.newFixedThreadPool(8)) {
            for (Future<SaveResult> result : executor.invokeAll(saves)) {
                added += result.get().addedRecords();
            }
        }

        assertThat(added).isEqualTo(300);
        assertThat(store.findPlayer(Game.STAR_RAIL, uid).orElseThrow().recordCount()).isEqualTo(300);
    }

    @Test
    void marksGapWhenNewRecordsDoNotOverlapStoredOnes() {
        String uid = "810000002";
        store.save(Game.STAR_RAIL, uid, range(uid, "11", 1, 50), false);

        List<GachaRecord> later = new ArrayList<>(range(uid, "11", 100, 150));
        later.addAll(range(uid, "12", 151, 160));  // 광추 배너는 저장된 기록이 없어서 끊긴 게 아니다
        store.save(Game.STAR_RAIL, uid, later, false);
        // 겹치게 다시 불러오면 끊긴 곳이 더 생기지 않는다
        store.save(Game.STAR_RAIL, uid, range(uid, "11", 140, 200), false);

        StoredHistory history = store.load(Game.STAR_RAIL, uid);
        assertThat(history.records()).hasSize(50 + 51 + 10 + 40);
        assertThat(history.gapIds()).containsExactly(id(100));
    }

    @Test
    void fullHistoryStaysOnceKnownAndIsNotClaimedForALaterWindow() {
        String full = "810000003";
        store.save(Game.ZZZ, full, range(full, "2", 1, 20), true);
        store.save(Game.ZZZ, full, range(full, "2", 10, 40), false);
        assertThat(store.findPlayer(Game.ZZZ, full).orElseThrow().fullHistory()).isTrue();

        String truncated = "810000004";
        store.save(Game.ZZZ, truncated, range(truncated, "2", 1, 20), false);
        // 저장된 기록이 새 기록보다 오래됐으니 새 기록이 첫 뽑기부터라는 말은 맞지 않다
        SaveResult result = store.save(Game.ZZZ, truncated, range(truncated, "2", 10, 40), true);
        assertThat(result.fullHistory()).isFalse();
        assertThat(store.findPlayer(Game.ZZZ, truncated).orElseThrow().fullHistory()).isFalse();
    }

    @Test
    void mergeIfSavedIgnoresAccountsThatAreNotSaved() {
        String uid = "810000005";
        assertThat(store.mergeIfSaved(Game.GENSHIN, uid, range(uid, "301", 1, 10), false)).isEmpty();
        assertThat(store.findPlayer(Game.GENSHIN, uid)).isEmpty();
    }

    private static List<GachaRecord> range(String uid, String gachaType, int from, int to) {
        List<GachaRecord> records = new ArrayList<>();
        for (int n = from; n <= to; n++) {
            records.add(new GachaRecord(id(n), uid, gachaType, "2001", "20000", "아이템", "캐릭터", n % 50 == 0 ? 5 : 3,
                    "2026-05-01 12:00:00"));
        }
        return records;
    }

    private static String id(int n) {
        return Long.toString(1_700_000_000_000_000_000L + n);
    }
}
