package io.github.mb8019.warpluck.store;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import io.github.mb8019.warpluck.gacha.GachaRecord;
import io.github.mb8019.warpluck.game.BannerType;
import io.github.mb8019.warpluck.game.Game;

/** UID별로 저장한 뽑기 기록. id가 같으면 같은 뽑기이므로 새 id만 추가한다. */
@Repository
public class GachaRecordStore {

    private final JdbcClient jdbc;
    private final JdbcTemplate jdbcTemplate;

    public GachaRecordStore(JdbcClient jdbc, JdbcTemplate jdbcTemplate) {
        this.jdbc = jdbc;
        this.jdbcTemplate = jdbcTemplate;
    }

    /** 이 UID의 기록을 저장한다 (처음이면 계정을 만들고, 있으면 새 기록만 추가한다) */
    @Transactional
    public SaveResult save(Game game, String uid, Collection<GachaRecord> records, boolean fullHistory) {
        jdbc.sql("insert into player (game, uid, full_history, updated_at) values (:game, :uid, :full, :now) on conflict do nothing")
                .param("game", game.slug()).param("uid", uid).param("full", fullHistory).param("now", Timestamp.from(Instant.now()))
                .update();
        return merge(game, uid, records, fullHistory).orElseThrow();
    }

    /** 이미 저장한 계정일 때만 새 기록을 추가한다. 저장하지 않았거나 그 사이 지웠으면 아무것도 하지 않는다 */
    @Transactional
    public Optional<SaveResult> mergeIfSaved(Game game, String uid, Collection<GachaRecord> records, boolean fullHistory) {
        return merge(game, uid, records, fullHistory);
    }

    /**
     * 계정 행을 잠그고 합친다. 같은 UID를 동시에 저장해도 한 번에 하나씩 처리돼서 같은 기록을 두 번 넣지 않는다.
     *
     * <ul>
     *   <li>"첫 뽑기부터 있음"은 한 번 맞으면 유지한다. 새로 불러온 기록보다 오래된 기록이 이미 있으면
     *       새 기록이 처음부터라는 말은 맞지 않으므로 받아들이지 않는다.</li>
     *   <li>배너마다 저장된 기록과 새 기록이 하나도 겹치지 않으면, 그 사이 기록은 보관 기간이 지나 사라졌을 수 있다.
     *       새 기록 중 가장 오래된 것에 경계 표시를 한다.</li>
     * </ul>
     */
    private Optional<SaveResult> merge(Game game, String uid, Collection<GachaRecord> records, boolean fullHistory) {
        Optional<Boolean> storedFull = jdbc.sql("select full_history from player where game = :game and uid = :uid for update")
                .param("game", game.slug()).param("uid", uid)
                .query(Boolean.class).optional();
        if (storedFull.isEmpty()) {
            return Optional.empty();
        }
        Map<String, String> known = new HashMap<>();
        jdbc.sql("select id, gacha_type from gacha_record where game = :game and uid = :uid")
                .param("game", game.slug()).param("uid", uid)
                .query((rs, row) -> known.put(rs.getString("id"), bannerKey(game, rs.getString("gacha_type"))))
                .list();

        List<GachaRecord> own = records.stream().filter(record -> uid.equals(record.uid())).toList();
        Set<String> seen = new HashSet<>();
        List<GachaRecord> fresh = own.stream()
                .filter(record -> !known.containsKey(record.id()) && seen.add(record.id()))
                .sorted(GachaRecord.CHRONOLOGICAL)
                .toList();
        Set<String> gaps = gapsBefore(game, known, own, fresh);

        boolean full = storedFull.get() || fullHistory && (known.isEmpty() || startsBeforeStored(known.keySet(), own));
        jdbc.sql("update player set full_history = :full, updated_at = :now where game = :game and uid = :uid")
                .param("full", full).param("now", Timestamp.from(Instant.now())).param("game", game.slug()).param("uid", uid)
                .update();
        jdbcTemplate.batchUpdate("""
                insert into gacha_record (game, uid, id, gacha_type, gacha_id, item_id, name, item_type, rank_type, pulled_at, gap_before)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                fresh, 500, (statement, record) -> {
                    statement.setString(1, game.slug());
                    statement.setString(2, uid);
                    statement.setString(3, record.id());
                    statement.setString(4, record.gachaType());
                    statement.setString(5, truncate(record.gachaId(), 32));
                    statement.setString(6, truncate(record.itemId(), 32));
                    statement.setString(7, truncate(record.name(), 128));
                    statement.setString(8, truncate(record.itemType(), 64));
                    statement.setInt(9, record.rank());
                    statement.setString(10, truncate(record.time(), 32));
                    statement.setBoolean(11, gaps.contains(record.id()));
                });
        return Optional.of(new SaveResult(fresh.size(), full));
    }

    /** 배너마다: 저장된 기록이 있고, 새로 받은 기록이 그것과 하나도 겹치지 않으면 새 기록 중 가장 오래된 것 앞이 비었을 수 있다 */
    private static Set<String> gapsBefore(Game game, Map<String, String> known, List<GachaRecord> own, List<GachaRecord> fresh) {
        Set<String> storedBanners = new HashSet<>(known.values());
        Set<String> overlapping = new HashSet<>();
        for (GachaRecord record : own) {
            if (known.containsKey(record.id())) {
                overlapping.add(bannerKey(game, record.gachaType()));
            }
        }
        Set<String> gaps = new HashSet<>();
        Set<String> marked = new HashSet<>();
        for (GachaRecord record : fresh) {
            String banner = bannerKey(game, record.gachaType());
            if (storedBanners.contains(banner) && !overlapping.contains(banner) && marked.add(banner)) {
                gaps.add(record.id());
            }
        }
        return gaps;
    }

    /** 새로 받은 기록 중 가장 오래된 것이 저장된 어떤 기록보다도 오래됐는지 */
    private static boolean startsBeforeStored(Set<String> storedIds, List<GachaRecord> own) {
        return own.stream().min(GachaRecord.CHRONOLOGICAL)
                .map(oldest -> storedIds.stream().allMatch(id -> CHRONOLOGICAL_ID.compare(oldest.id(), id) < 0))
                .orElse(false);
    }

    private static final Comparator<String> CHRONOLOGICAL_ID = Comparator.comparingInt(String::length).thenComparing(Comparator.naturalOrder());

    private static String bannerKey(Game game, String gachaType) {
        return game.bannerOf(gachaType).map(BannerType::key).orElse(gachaType);
    }

    public Optional<StoredPlayer> findPlayer(Game game, String uid) {
        return jdbc.sql("""
                select p.full_history, p.updated_at,
                       (select count(*) from gacha_record r where r.game = p.game and r.uid = p.uid) as record_count
                from player p where p.game = :game and p.uid = :uid""")
                .param("game", game.slug()).param("uid", uid)
                .query((rs, row) -> new StoredPlayer(game, uid, rs.getBoolean("full_history"),
                        rs.getTimestamp("updated_at").toInstant(), rs.getInt("record_count")))
                .optional();
    }

    public StoredHistory load(Game game, String uid) {
        Set<String> gapIds = new HashSet<>();
        List<GachaRecord> records = jdbc.sql("""
                select id, uid, gacha_type, gacha_id, item_id, name, item_type, rank_type, pulled_at, gap_before
                from gacha_record where game = :game and uid = :uid""")
                .param("game", game.slug()).param("uid", uid)
                .query((rs, row) -> {
                    if (rs.getBoolean("gap_before")) {
                        gapIds.add(rs.getString("id"));
                    }
                    return new GachaRecord(rs.getString("id"), rs.getString("uid"), rs.getString("gacha_type"),
                            rs.getString("gacha_id"), rs.getString("item_id"), rs.getString("name"), rs.getString("item_type"),
                            rs.getInt("rank_type"), rs.getString("pulled_at"));
                })
                .list();
        return new StoredHistory(records, Set.copyOf(gapIds));
    }

    @Transactional
    public boolean delete(Game game, String uid) {
        jdbc.sql("delete from gacha_record where game = :game and uid = :uid").param("game", game.slug()).param("uid", uid).update();
        return jdbc.sql("delete from player where game = :game and uid = :uid").param("game", game.slug()).param("uid", uid).update() > 0;
    }

    private static String truncate(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}
