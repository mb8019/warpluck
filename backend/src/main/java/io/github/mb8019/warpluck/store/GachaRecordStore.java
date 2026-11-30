package io.github.mb8019.warpluck.store;

import java.security.SecureRandom;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Base64;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import io.github.mb8019.warpluck.config.UserFacingException;
import io.github.mb8019.warpluck.gacha.GachaRecord;
import io.github.mb8019.warpluck.game.BannerType;
import io.github.mb8019.warpluck.game.Game;

/** UID별로 저장한 뽑기 기록. id가 같으면 같은 뽑기이므로 새 id만 추가한다. */
@Repository
public class GachaRecordStore {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final JdbcClient jdbc;
    private final JdbcTemplate jdbcTemplate;

    public GachaRecordStore(JdbcClient jdbc, JdbcTemplate jdbcTemplate) {
        this.jdbc = jdbc;
        this.jdbcTemplate = jdbcTemplate;
    }

    /** 이 UID의 기록을 저장한다 (처음이면 계정을 만들고, 있으면 새 기록만 추가한다) */
    @Transactional
    public SaveResult save(Game game, String uid, Collection<GachaRecord> records, boolean fullHistory) {
        // 같은 UID를 동시에 지우는 요청이 끼어들면, 계정 행을 만든 직후 지워져 잠글 행이 없을 수 있다.
        // 다음 문장은 지운 결과를 보므로 다시 만들고 잠그면 된다
        for (int attempt = 1; ; attempt++) {
            // created_at은 처음 저장할 때만 적는다 (다시 저장할 때는 이 문장이 아무것도 하지 않는다)
            jdbc.sql("insert into player (game, uid, full_history, updated_at, created_at) values (:game, :uid, :full, :now, :now) on conflict do nothing")
                    .param("game", game.slug()).param("uid", uid).param("full", fullHistory).param("now", now())
                    .update();
            Optional<SaveResult> result = merge(game, uid, records, fullHistory);
            if (result.isPresent()) {
                return result.get();
            }
            if (attempt == 10) {
                throw new UserFacingException(HttpStatus.CONFLICT, "같은 계정을 동시에 저장·삭제하고 있어요. 잠시 후 다시 시도해 주세요.");
            }
        }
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
                .param("full", full).param("now", now()).param("game", game.slug()).param("uid", uid)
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

    /** 새로 받은 기록 중 가장 오래된 것보다 더 오래된 기록이 저장돼 있지 않은지 (같은 기록이 이미 저장된 경우는 괜찮다) */
    private static boolean startsBeforeStored(Set<String> storedIds, List<GachaRecord> own) {
        return own.stream().min(GachaRecord.CHRONOLOGICAL)
                .map(oldest -> storedIds.stream().allMatch(id -> CHRONOLOGICAL_ID.compare(oldest.id(), id) <= 0))
                .orElse(false);
    }

    private static final Comparator<String> CHRONOLOGICAL_ID = Comparator.comparingInt(String::length).thenComparing(Comparator.naturalOrder());

    private static String bannerKey(Game game, String gachaType) {
        return game.bannerOf(gachaType).map(BannerType::key).orElse(gachaType);
    }

    public Optional<StoredPlayer> findPlayer(Game game, String uid) {
        return jdbc.sql("""
                select p.full_history, p.updated_at, p.refetch_full,
                       (select count(*) from gacha_record r where r.game = p.game and r.uid = p.uid) as record_count
                from player p where p.game = :game and p.uid = :uid""")
                .param("game", game.slug()).param("uid", uid)
                .query((rs, row) -> new StoredPlayer(game, uid, rs.getBoolean("full_history"),
                        rs.getObject("updated_at", OffsetDateTime.class).toInstant(), rs.getInt("record_count"),
                        rs.getBoolean("refetch_full")))
                .optional();
    }

    /** 저장한 계정이 운 비교 목록에 어떻게 올라 있는지. 저장한 적이 없으면 비어 있다 */
    public Optional<PlayerListing> listing(Game game, String uid) {
        return jdbc.sql("select listed, memo, list_key from player where game = :game and uid = :uid")
                .param("game", game.slug()).param("uid", uid)
                .query((rs, row) -> new PlayerListing(rs.getBoolean("listed"), rs.getString("memo"), rs.getString("list_key")))
                .optional();
    }

    /**
     * 저장한 계정을 운 비교 목록에 올리거나 내리고 메모를 바꾼다. 목록에서 쓸 무작위 이름이 없으면 올릴 때 붙인다
     * (내렸다 다시 올려도 같은 이름을 쓴다). 저장한 적이 없는 계정이면 아무것도 하지 않는다
     */
    @Transactional
    public Optional<PlayerListing> setListing(Game game, String uid, boolean listed, String memo) {
        Optional<PlayerListing> current = jdbc.sql("select listed, memo, list_key from player where game = :game and uid = :uid for update")
                .param("game", game.slug()).param("uid", uid)
                .query((rs, row) -> new PlayerListing(rs.getBoolean("listed"), rs.getString("memo"), rs.getString("list_key")))
                .optional();
        if (current.isEmpty()) {
            return Optional.empty();
        }
        String key = current.get().key() != null || !listed ? current.get().key() : newListKey();
        jdbc.sql("update player set listed = :listed, memo = :memo, list_key = :key where game = :game and uid = :uid")
                .param("listed", listed).param("memo", memo).param("key", key).param("game", game.slug()).param("uid", uid)
                .update();
        return Optional.of(new PlayerListing(listed, memo, key));
    }

    /**
     * 운 비교 목록에 올린 계정 (최근에 저장한 것부터). 목록에서 쓸 이름이 아직 없는 계정(이 기능 전에 저장했거나
     * 방금 저장한 계정)에는 여기서 이름을 붙인다
     */
    @Transactional
    public List<ListedPlayer> listed(Game game, int limit) {
        List<String> unnamed = jdbc.sql("select uid from player where game = :game and listed and list_key is null")
                .param("game", game.slug()).query(String.class).list();
        for (String uid : unnamed) {
            // 동시에 붙이려는 요청이 있어도 먼저 붙은 이름을 덮어쓰지 않는다
            jdbc.sql("update player set list_key = :key where game = :game and uid = :uid and list_key is null")
                    .param("key", newListKey()).param("game", game.slug()).param("uid", uid)
                    .update();
        }
        return jdbc.sql("select list_key, uid, memo, updated_at, created_at from player where game = :game and listed and list_key is not null "
                        + "order by updated_at desc, uid limit :limit")
                .param("game", game.slug()).param("limit", limit)
                .query(GachaRecordStore::listedPlayer)
                .list();
    }

    /** 목록의 이름이 가리키는 계정 (목록에서 내렸거나 지웠으면 비어 있다) */
    public Optional<ListedPlayer> listedByKey(Game game, String key) {
        return jdbc.sql("select list_key, uid, memo, updated_at, created_at from player where game = :game and list_key = :key and listed")
                .param("game", game.slug()).param("key", key)
                .query(GachaRecordStore::listedPlayer)
                .optional();
    }

    private static ListedPlayer listedPlayer(ResultSet rs, int row) throws SQLException {
        OffsetDateTime created = rs.getObject("created_at", OffsetDateTime.class);
        return new ListedPlayer(rs.getString("list_key"), rs.getString("uid"), rs.getString("memo"),
                rs.getObject("updated_at", OffsetDateTime.class).toInstant(), created == null ? null : created.toInstant());
    }

    /** 추측할 수 없는 무작위 이름 (URL에 그대로 쓸 수 있는 22글자) */
    private static String newListKey() {
        byte[] bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** 처음부터 끝까지 다시 받아 합쳤으니 빈 곳이 채워졌다: 다음부터는 저장된 기록에서 멈춰도 된다 */
    public void markRefetched(Game game, String uid) {
        jdbc.sql("update player set refetch_full = false where game = :game and uid = :uid and refetch_full")
                .param("game", game.slug()).param("uid", uid)
                .update();
    }

    /** 이 UID로 저장한 기록 id들. 다시 불러올 때 여기에 닿으면 그보다 오래된 기록은 받지 않는다 */
    public Set<String> savedIds(Game game, String uid) {
        return new HashSet<>(jdbc.sql("select id from gacha_record where game = :game and uid = :uid")
                .param("game", game.slug()).param("uid", uid)
                .query(String.class).list());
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

    /** 계정 행부터 지운다 (저장과 같은 잠금 순서라 동시에 저장해도 교착되지 않는다). 기록은 외래 키로 함께 지워진다 */
    @Transactional
    public boolean delete(Game game, String uid) {
        Optional<String> group = linkId(game, uid);
        boolean deleted = jdbc.sql("delete from player where game = :game and uid = :uid").param("game", game.slug()).param("uid", uid).update() > 0;
        group.ifPresent(this::dissolveIfAlone);
        return deleted;
    }

    /**
     * 저장된 계정들을 한 묶음으로 잇는다. 이미 다른 묶음에 있던 계정이 있으면 그 묶음들도 하나로 합친다.
     * 한 묶음에는 게임마다 계정 하나만 둔다: 같은 게임의 다른 계정이 묶음에 있으면 그 계정은 묶음에서 빠진다.
     * 같은 계정들을 동시에 이어도 꼬이지 않게 정해진 순서로 잠근다
     */
    @Transactional
    public void link(List<LinkedPlayer> players) {
        Set<String> groups = new LinkedHashSet<>();
        List<LinkedPlayer> ordered = players.stream()
                .sorted(Comparator.comparing(LinkedPlayer::game).thenComparing(LinkedPlayer::uid))
                .toList();
        for (LinkedPlayer player : ordered) {
            List<Optional<String>> rows = jdbc.sql("select link_id from player where game = :game and uid = :uid for update")
                    .param("game", player.game()).param("uid", player.uid())
                    .query((rs, row) -> Optional.ofNullable(rs.getString("link_id")))
                    .list();
            if (rows.isEmpty()) {
                throw new UserFacingException(HttpStatus.CONFLICT, "UID로 저장한 계정만 연결할 수 있어요. 먼저 모두 저장해 주세요.");
            }
            rows.getFirst().ifPresent(groups::add);
        }
        String group = groups.isEmpty() ? UUID.randomUUID().toString() : groups.iterator().next();
        for (String other : groups) {
            if (!other.equals(group)) {
                jdbc.sql("update player set link_id = :group where link_id = :other").param("group", group).param("other", other).update();
            }
        }
        for (LinkedPlayer player : ordered) {
            jdbc.sql("update player set link_id = null where link_id = :group and game = :game and uid <> :uid")
                    .param("group", group).param("game", player.game()).param("uid", player.uid())
                    .update();
            jdbc.sql("update player set link_id = :group where game = :game and uid = :uid")
                    .param("group", group).param("game", player.game()).param("uid", player.uid())
                    .update();
        }
    }

    /** 이 계정과 같은 묶음에 있는 다른 계정들 (묶여 있지 않으면 빈 목록) */
    public List<LinkedPlayer> linked(Game game, String uid) {
        return jdbc.sql("""
                select o.game, o.uid from player p join player o on o.link_id = p.link_id
                where p.game = :game and p.uid = :uid and not (o.game = p.game and o.uid = p.uid)
                order by o.game, o.uid""")
                .param("game", game.slug()).param("uid", uid)
                .query((rs, row) -> new LinkedPlayer(rs.getString("game"), rs.getString("uid")))
                .list();
    }

    /** 이 계정만 묶음에서 뺀다. 묶음에 하나만 남으면 그것도 푼다 */
    @Transactional
    public void unlink(Game game, String uid) {
        Optional<String> group = linkId(game, uid);
        jdbc.sql("update player set link_id = null where game = :game and uid = :uid").param("game", game.slug()).param("uid", uid).update();
        group.ifPresent(this::dissolveIfAlone);
    }

    private Optional<String> linkId(Game game, String uid) {
        return jdbc.sql("select link_id from player where game = :game and uid = :uid")
                .param("game", game.slug()).param("uid", uid)
                .query((rs, row) -> Optional.ofNullable(rs.getString("link_id")))
                .optional()
                .flatMap(id -> id);
    }

    private void dissolveIfAlone(String group) {
        jdbc.sql("update player set link_id = null where link_id = :group and (select count(*) from player where link_id = :group) < 2")
                .param("group", group)
                .update();
    }

    /** 시간대를 붙여 저장한다 (서버 시간대가 바뀌어도 같은 순간으로 읽힌다) */
    private static OffsetDateTime now() {
        return OffsetDateTime.now(ZoneOffset.UTC);
    }

    private static String truncate(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}
