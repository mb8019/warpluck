package io.github.mb8019.warpluck.store;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import io.github.mb8019.warpluck.gacha.GachaRecord;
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

    /** 이 UID의 기록만 추가하고, 새로 추가된 개수를 돌려준다 */
    @Transactional
    public int save(Game game, String uid, Collection<GachaRecord> records, boolean fullHistory) {
        Timestamp now = Timestamp.from(Instant.now());
        int updated = jdbc.sql("update player set full_history = :full, updated_at = :now where game = :game and uid = :uid")
                .param("full", fullHistory).param("now", now).param("game", game.slug()).param("uid", uid)
                .update();
        if (updated == 0) {
            jdbc.sql("insert into player (game, uid, full_history, updated_at) values (:game, :uid, :full, :now)")
                    .param("game", game.slug()).param("uid", uid).param("full", fullHistory).param("now", now)
                    .update();
        }
        Set<String> known = new HashSet<>(jdbc.sql("select id from gacha_record where game = :game and uid = :uid")
                .param("game", game.slug()).param("uid", uid)
                .query(String.class).list());
        List<GachaRecord> fresh = records.stream()
                .filter(record -> uid.equals(record.uid()) && known.add(record.id()))
                .toList();
        jdbcTemplate.batchUpdate("""
                insert into gacha_record (game, uid, id, gacha_type, gacha_id, item_id, name, item_type, rank_type, pulled_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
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
                });
        return fresh.size();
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

    public List<GachaRecord> loadRecords(Game game, String uid) {
        return jdbc.sql("""
                select id, uid, gacha_type, gacha_id, item_id, name, item_type, rank_type, pulled_at
                from gacha_record where game = :game and uid = :uid""")
                .param("game", game.slug()).param("uid", uid)
                .query((rs, row) -> new GachaRecord(rs.getString("id"), rs.getString("uid"), rs.getString("gacha_type"),
                        rs.getString("gacha_id"), rs.getString("item_id"), rs.getString("name"), rs.getString("item_type"),
                        rs.getInt("rank_type"), rs.getString("pulled_at")))
                .list();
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
