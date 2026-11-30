package io.github.mb8019.warpluck.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import io.github.mb8019.warpluck.config.UserFacingException;
import io.github.mb8019.warpluck.gacha.GachaRecord;
import io.github.mb8019.warpluck.game.Game;

@SpringBootTest(properties = {"warpluck.ai.api-key=", "warpluck.limbus.enabled=false", "warpluck.enka.enabled=false"})
class GachaRecordStoreTest {

    @Autowired
    private GachaRecordStore store;

    @Autowired
    private org.springframework.jdbc.core.simple.JdbcClient jdbc;

    @Test
    void theListSaysWhenAnAccountWasFirstSavedAndThatDoesNotMoveWhenItIsSavedAgain() throws Exception {
        String uid = "810000077";
        java.time.Instant before = java.time.Instant.now().minusSeconds(1);
        store.save(Game.STAR_RAIL, uid, range(uid, "11", 1, 10), false);
        ListedPlayer first = store.listed(Game.STAR_RAIL, 100).stream().filter(player -> player.uid().equals(uid)).findFirst().orElseThrow();
        // 처음 저장한 때 = 등록한 때 (마지막으로 저장한 때는 기록을 다 넣은 뒤라 그보다 조금 늦다)
        assertThat(first.createdAt()).isBetween(before, java.time.Instant.now().plusSeconds(1));
        assertThat(first.createdAt()).isBeforeOrEqualTo(first.updatedAt());
        assertThat(java.time.Duration.between(first.createdAt(), first.updatedAt())).isLessThan(java.time.Duration.ofSeconds(5));

        // 다시 저장하면(최신으로 만들면) 마지막으로 저장한 때만 바뀌고 등록한 때는 그대로다
        Thread.sleep(20);
        store.save(Game.STAR_RAIL, uid, range(uid, "11", 5, 20), false);
        Thread.sleep(20);
        store.mergeIfSaved(Game.STAR_RAIL, uid, range(uid, "11", 15, 30), false);
        ListedPlayer later = store.listed(Game.STAR_RAIL, 100).stream().filter(player -> player.uid().equals(uid)).findFirst().orElseThrow();
        assertThat(later.createdAt()).isEqualTo(first.createdAt());
        assertThat(later.updatedAt()).isAfter(first.updatedAt());
        assertThat(store.listedByKey(Game.STAR_RAIL, later.key()).orElseThrow().createdAt()).isEqualTo(first.createdAt());

        // 등록한 때를 적기 전에 저장한 계정(예전 자료)은 비어 있다: 목록은 그대로 나온다
        jdbc.sql("update player set created_at = null where game = 'starrail' and uid = :uid").param("uid", uid).update();
        ListedPlayer old = store.listed(Game.STAR_RAIL, 100).stream().filter(player -> player.uid().equals(uid)).findFirst().orElseThrow();
        assertThat(old.createdAt()).isNull();
        assertThat(old.updatedAt()).isEqualTo(later.updatedAt());
        // 그런 계정을 다시 저장해도 등록한 때를 지어내지 않는다
        store.save(Game.STAR_RAIL, uid, range(uid, "11", 31, 35), false);
        assertThat(store.listedByKey(Game.STAR_RAIL, old.key()).orElseThrow().createdAt()).isNull();

        // 지웠다가 다시 저장하면 새로 등록한 것이다
        assertThat(store.delete(Game.STAR_RAIL, uid)).isTrue();
        store.save(Game.STAR_RAIL, uid, range(uid, "11", 1, 10), false);
        assertThat(store.listed(Game.STAR_RAIL, 100).stream().filter(player -> player.uid().equals(uid)).findFirst().orElseThrow().createdAt()).isNotNull();
    }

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

    @Test
    void fullHistoryCanBeAddedWhenTheFetchStartsAtTheFirstStoredRecord() {
        String uid = "810000006";
        store.save(Game.STAR_RAIL, uid, range(uid, "11", 1, 30), false);
        // 같은 첫 기록부터 다시 받았고 "첫 뽑기부터 있음"을 골랐다: 더 오래된 저장 기록이 없으니 받아들인다
        assertThat(store.save(Game.STAR_RAIL, uid, range(uid, "11", 1, 40), true).fullHistory()).isTrue();
    }

    @Test
    void savingWhileTheSameUidIsDeletedNeverFails() throws Exception {
        String uid = "810000007";
        List<GachaRecord> records = range(uid, "11", 1, 50);
        List<Callable<Object>> tasks = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            tasks.add(i % 2 == 0 ? () -> store.save(Game.STAR_RAIL, uid, records, false) : () -> store.delete(Game.STAR_RAIL, uid));
        }
        try (ExecutorService executor = Executors.newFixedThreadPool(8)) {
            for (Future<Object> result : executor.invokeAll(tasks)) {
                result.get();
            }
        }
        store.save(Game.STAR_RAIL, uid, records, false);
        assertThat(store.findPlayer(Game.STAR_RAIL, uid).orElseThrow().recordCount()).isEqualTo(50);
    }

    @Test
    void updatedAtIsStoredAsAnInstant() {
        String uid = "810000008";
        java.time.Instant before = java.time.Instant.now().minusSeconds(1);
        store.save(Game.ZZZ, uid, range(uid, "2", 1, 5), false);
        assertThat(store.findPlayer(Game.ZZZ, uid).orElseThrow().updatedAt()).isBetween(before, java.time.Instant.now().plusSeconds(1));
    }

    @Test
    void linksSavedPlayersAcrossGamesAndMergesGroups() {
        store.save(Game.GENSHIN, "820000001", range("820000001", "301", 1, 5), false);
        store.save(Game.STAR_RAIL, "820000002", range("820000002", "11", 1, 5), false);
        store.save(Game.ZZZ, "1320000003", range("1320000003", "2", 1, 5), false);
        LinkedPlayer genshin = new LinkedPlayer("genshin", "820000001");
        LinkedPlayer starrail = new LinkedPlayer("starrail", "820000002");
        LinkedPlayer zzz = new LinkedPlayer("zzz", "1320000003");

        // 처음에는 묶여 있지 않다
        assertThat(store.linked(Game.GENSHIN, "820000001")).isEmpty();

        store.link(List.of(genshin, starrail));
        assertThat(store.linked(Game.GENSHIN, "820000001")).containsExactly(starrail);
        assertThat(store.linked(Game.STAR_RAIL, "820000002")).containsExactly(genshin);

        // 나중에 젠레스를 스타레일과 이으면 원신이 있던 묶음에 합쳐진다
        store.link(List.of(starrail, zzz));
        assertThat(store.linked(Game.ZZZ, "1320000003")).containsExactly(genshin, starrail);

        // 하나를 빼면 나머지 둘은 그대로 묶여 있다
        store.unlink(Game.STAR_RAIL, "820000002");
        assertThat(store.linked(Game.STAR_RAIL, "820000002")).isEmpty();
        assertThat(store.linked(Game.GENSHIN, "820000001")).containsExactly(zzz);

        // 저장을 지우면 묶음에서도 빠지고, 혼자 남은 계정은 풀린다 (다시 저장해도 묶여 있지 않다)
        store.delete(Game.ZZZ, "1320000003");
        assertThat(store.linked(Game.GENSHIN, "820000001")).isEmpty();
        store.save(Game.ZZZ, "1320000003", range("1320000003", "2", 1, 5), false);
        assertThat(store.linked(Game.ZZZ, "1320000003")).isEmpty();
    }

    @Test
    void aGroupKeepsOneAccountPerGame() {
        store.save(Game.GENSHIN, "820000021", range("820000021", "301", 1, 5), false);
        store.save(Game.STAR_RAIL, "820000022", range("820000022", "11", 1, 5), false);
        store.save(Game.STAR_RAIL, "820000023", range("820000023", "11", 1, 5), false);
        LinkedPlayer genshin = new LinkedPlayer("genshin", "820000021");
        store.link(List.of(genshin, new LinkedPlayer("starrail", "820000022")));

        // 같은 원신 계정을 다른 스타레일 계정과 이으면, 먼저 있던 스타레일 계정은 묶음에서 빠진다
        store.link(List.of(genshin, new LinkedPlayer("starrail", "820000023")));

        assertThat(store.linked(Game.GENSHIN, "820000021")).containsExactly(new LinkedPlayer("starrail", "820000023"));
        assertThat(store.linked(Game.STAR_RAIL, "820000022")).isEmpty();
    }

    @Test
    void linkingNeedsSavedPlayers() {
        store.save(Game.GENSHIN, "820000011", range("820000011", "301", 1, 5), false);

        assertThatThrownBy(() -> store.link(List.of(new LinkedPlayer("genshin", "820000011"), new LinkedPlayer("starrail", "820000012"))))
                .isInstanceOf(UserFacingException.class)
                .hasMessageContaining("저장한 계정만");
        // 실패하면 아무것도 묶이지 않는다
        assertThat(store.linked(Game.GENSHIN, "820000011")).isEmpty();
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

    @Test
    void aSavedPlayerIsListedWithANameThatStaysTheSame() {
        String uid = "810000091";
        assertThat(store.listing(Game.STAR_RAIL, uid)).isEmpty();
        assertThat(store.setListing(Game.STAR_RAIL, uid, true, "없는 계정")).isEmpty();

        // 저장하면 목록에 올라간다. 목록에서 쓸 이름은 목록을 처음 낼 때 붙는다 (이 기능 전에 저장한 계정도 같은 길로 붙는다)
        store.save(Game.STAR_RAIL, uid, range(uid, "11", 1, 10), false);
        assertThat(store.listing(Game.STAR_RAIL, uid)).contains(new PlayerListing(true, null, null));
        ListedPlayer first = store.listed(Game.STAR_RAIL, 100).stream().filter(player -> player.uid().equals(uid)).findFirst().orElseThrow();
        assertThat(first.key()).matches("[A-Za-z0-9_-]{22}");
        assertThat(first.memo()).isNull();
        // 다시 내도 같은 이름이고, 한 계정은 한 줄만 나온다
        assertThat(store.listed(Game.STAR_RAIL, 100)).filteredOn(player -> player.uid().equals(uid))
                .singleElement()
                .satisfies(player -> assertThat(player.key()).isEqualTo(first.key()));

        PlayerListing listed = store.setListing(Game.STAR_RAIL, uid, true, "민수 본계").orElseThrow();
        assertThat(listed).isEqualTo(new PlayerListing(true, "민수 본계", first.key()));
        assertThat(store.listedByKey(Game.STAR_RAIL, listed.key())).map(ListedPlayer::uid).contains(uid);
        // 다른 게임의 목록에는 없다
        assertThat(store.listedByKey(Game.GENSHIN, listed.key())).isEmpty();
        assertThat(store.listed(Game.GENSHIN, 100)).noneMatch(player -> player.uid().equals(uid));

        // 기록을 더 저장해도(다시 불러와 최신으로 만들어도) 같은 줄 그대로다: 두 줄이 되지 않고 이름과 메모도 그대로
        store.save(Game.STAR_RAIL, uid, range(uid, "11", 5, 20), false);
        store.mergeIfSaved(Game.STAR_RAIL, uid, range(uid, "11", 15, 30), false);
        assertThat(store.listing(Game.STAR_RAIL, uid)).contains(listed);
        assertThat(store.listed(Game.STAR_RAIL, 100)).filteredOn(player -> player.uid().equals(uid))
                .singleElement()
                .satisfies(player -> {
                    assertThat(player.key()).isEqualTo(first.key());
                    assertThat(player.memo()).isEqualTo("민수 본계");
                });
        assertThat(store.findPlayer(Game.STAR_RAIL, uid).orElseThrow().recordCount()).isEqualTo(30);

        // 메모만 지우기, 목록에서 내리기: 이름은 그대로 두어 다시 올리면 같은 이름을 쓴다
        assertThat(store.setListing(Game.STAR_RAIL, uid, true, null).orElseThrow()).isEqualTo(new PlayerListing(true, null, listed.key()));
        assertThat(store.setListing(Game.STAR_RAIL, uid, false, "내린 뒤 메모").orElseThrow().key()).isEqualTo(listed.key());
        assertThat(store.listed(Game.STAR_RAIL, 100)).noneMatch(player -> player.uid().equals(uid));
        assertThat(store.listedByKey(Game.STAR_RAIL, listed.key())).isEmpty();
        // 내린 계정은 기록을 더 저장해도 다시 올라가지 않는다
        store.save(Game.STAR_RAIL, uid, range(uid, "11", 31, 35), false);
        assertThat(store.listed(Game.STAR_RAIL, 100)).noneMatch(player -> player.uid().equals(uid));
        assertThat(store.setListing(Game.STAR_RAIL, uid, true, "다시").orElseThrow().key()).isEqualTo(listed.key());

        // 저장을 지우면 목록에서도 사라진다
        store.delete(Game.STAR_RAIL, uid);
        assertThat(store.listedByKey(Game.STAR_RAIL, listed.key())).isEmpty();
        assertThat(store.listing(Game.STAR_RAIL, uid)).isEmpty();
        assertThat(store.listed(Game.STAR_RAIL, 100)).noneMatch(player -> player.uid().equals(uid));
    }

    @Test
    void theListShowsTheMostRecentlySavedFirstAndEveryNameIsDifferent() {
        List<String> uids = List.of("810000092", "810000093", "810000094");
        for (String uid : uids) {
            store.save(Game.ZZZ, uid, List.of(), false);
        }
        // 가운데 계정을 다시 저장하면 맨 위로 온다
        store.save(Game.ZZZ, uids.get(1), List.of(), false);
        List<ListedPlayer> listed = store.listed(Game.ZZZ, 100).stream().filter(player -> uids.contains(player.uid())).toList();
        assertThat(listed).extracting(ListedPlayer::uid).first().isEqualTo(uids.get(1));
        assertThat(listed).extracting(ListedPlayer::key).doesNotHaveDuplicates().hasSize(3);
        assertThat(store.listed(Game.ZZZ, 1)).hasSize(1);
        uids.forEach(uid -> store.delete(Game.ZZZ, uid));
    }
}
