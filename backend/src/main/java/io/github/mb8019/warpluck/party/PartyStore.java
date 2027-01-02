package io.github.mb8019.warpluck.party;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** 보스 파티의 저장. 누가 무엇을 해도 되는지도 여기서 본다: 로그인하면 누구나 참가할 수 있고, 참가하지 않은 파티는 아무것도 바꾸지 못한다 */
@Repository
public class PartyStore {

    static final String WEEK = "week";
    static final String MONTH = "month";
    /** 계정 하나가 들어가 있을 수 있는 파티 수 */
    static final int MAX_PARTIES = 10;
    static final int MAX_MEMBERS = 12;
    static final int MAX_BOSSES = 40;
    /** 참가할 수 있는 파티는 새로 만든 것부터 이만큼만 보여 준다 */
    static final int MAX_OPEN = 100;
    static final int MAX_PARTY_NAME = 20;
    static final int MAX_BOSS_NAME = 30;
    /** 종합게임: 사이트에 없는 게임까지 아무 게임이나. 보스 체크 대신 게임 이름(party.name)·시간·메모를 적는다 */
    static final String ETC = "etc";
    static final int MAX_GAME_NAME = 30;
    static final int MAX_TIME = 30;
    static final int MAX_MEMO = 100;

    private static final Pattern ID = Pattern.compile("[0-9a-f-]{36}");
    /** 게임 이름의 모양 (화면이 쓰는 이름: maplestory, starrail …). 어떤 게임이 있는지는 화면만 안다 */
    private static final Pattern GAME = Pattern.compile("[a-z]{2,20}");

    private static final String INVITE_LETTERS = "abcdefghijkmnpqrstuvwxyz23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    /** 바꾼 결과 */
    public enum Result {
        OK,
        /** 없는 파티·보스·사람이거나, 들어와 있지 않은 파티 */
        NOT_FOUND,
        /** 파티장만 할 수 있는 일 */
        NOT_LEADER,
        /** 자리가 없다 */
        FULL
    }

    /**
     * 내가 들어가 있지 않은 파티: 참가하기 전에 누가 있는지 본다.
     *
     * @param time   종합게임 파티에 적은 시간. 없으면 null
     * @param memo   종합게임 파티에 적은 메모. 없으면 null
     * @param bosses 넣은 보스의 이름
     * @param full   자리가 없는지
     */
    public record Open(String id, String game, String name, String time, String memo, List<PartyView.Member> members, List<String> bosses, boolean full) {
    }

    public record NewBoss(String name, String period) {
    }

    private record Seat(String memberId, boolean leader) {
    }

    private final JdbcClient jdbc;

    public PartyStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** 글을 다듬는다: 보이지 않는 글자(제어 문자, 글 방향을 뒤집는 글자, 짝 잃은 글자)를 빼고 빈칸을 하나로. 비었거나 길면 비어 있는 값 */
    static Optional<String> clean(String text, int max) {
        if (text == null || text.length() > 400) {
            return Optional.empty();
        }
        String cleaned = text.replaceAll("[\\s\\p{Z}]+", " ").replaceAll("\\p{C}", "").strip();
        return cleaned.isEmpty() || cleaned.length() > max ? Optional.empty() : Optional.of(cleaned);
    }

    static boolean isGame(String game) {
        return game != null && GAME.matcher(game).matches();
    }

    /** 내가 들어가 있는 파티 (들어간 순서) */
    @Transactional(readOnly = true)
    public List<PartyView> parties(String accountId, Instant now) {
        Map<String, List<PartyView.Member>> members = new LinkedHashMap<>();
        jdbc.sql("""
                        select m.party_id, m.id, m.account_id, a.name, a.username, a.avatar, a.discord_id from party_member m join account a on a.id = m.account_id
                        where m.party_id in (select party_id from party_member where account_id = :account)
                        order by m.joined_at, m.id""")
                .param("account", accountId)
                .query((rs, row) -> members.computeIfAbsent(rs.getString("party_id"), id -> new ArrayList<>())
                        .add(new PartyView.Member(rs.getString("id"), rs.getString("name"), rs.getString("username"),
                                PartyView.Member.avatarUrl(rs.getString("discord_id"), rs.getString("avatar")), accountId.equals(rs.getString("account_id")))))
                .list();
        Map<String, List<String>> going = new LinkedHashMap<>();
        jdbc.sql("""
                        select c.boss_id, c.member_id, c.cycle, b.period, p.game from party_check c
                        join party_boss b on b.id = c.boss_id join party p on p.id = b.party_id join party_member m on m.id = c.member_id
                        where b.party_id in (select party_id from party_member where account_id = :account)
                        order by m.joined_at, m.id""")
                .param("account", accountId)
                .query(rs -> {
                    // 지난 주(달)의 체크는 없는 것으로 본다
                    if (PartyCycle.at(now, rs.getString("game")).of(rs.getString("period")).equals(rs.getObject("cycle", LocalDate.class))) {
                        going.computeIfAbsent(rs.getString("boss_id"), id -> new ArrayList<>()).add(rs.getString("member_id"));
                    }
                });
        Map<String, List<PartyView.Boss>> bosses = new LinkedHashMap<>();
        jdbc.sql("""
                        select b.id, b.party_id, b.name, b.period, b.cleared_on, p.game from party_boss b join party p on p.id = b.party_id
                        where b.party_id in (select party_id from party_member where account_id = :account)
                        order by b.added_at, b.id""")
                .param("account", accountId)
                .query((rs, row) -> {
                    String period = rs.getString("period");
                    LocalDate cleared = rs.getObject("cleared_on", LocalDate.class);
                    return bosses.computeIfAbsent(rs.getString("party_id"), id -> new ArrayList<>())
                            .add(new PartyView.Boss(rs.getString("id"), rs.getString("name"), period,
                                    going.getOrDefault(rs.getString("id"), List.of()), PartyCycle.at(now, rs.getString("game")).of(period).equals(cleared)));
                })
                .list();
        return jdbc.sql("""
                        select p.id, p.game, p.name, p.play_time, p.memo from party p join party_member m on m.party_id = p.id
                        where m.account_id = :account order by m.joined_at, p.id""")
                .param("account", accountId)
                .query((rs, row) -> {
                    PartyCycle cycle = PartyCycle.at(now, rs.getString("game"));
                    return new PartyView(rs.getString("id"), rs.getString("game"), rs.getString("name"), rs.getString("play_time"), rs.getString("memo"), "", cycle.weekEnds(), cycle.monthEnds(),
                            members.getOrDefault(rs.getString("id"), List.of()), bosses.getOrDefault(rs.getString("id"), List.of()));
                })
                .list();
    }

    /** boss: 만들면서 같이 넣을 보스. 없으면 null */
    @Transactional
    public Result create(String accountId, String game, String name, NewBoss boss, Instant now) {
        return create(accountId, game, name, null, null, boss, now);
    }

    /** 종합게임 파티 */
    @Transactional
    public Result create(String accountId, String game, String name, String time, String memo, Instant now) {
        return create(accountId, game, name, time, memo, null, now);
    }

    private Result create(String accountId, String game, String name, String time, String memo, NewBoss boss, Instant now) {
        if (partyCount(accountId) >= MAX_PARTIES) {
            return Result.FULL;
        }
        String id = UUID.randomUUID().toString();
        jdbc.sql("insert into party (id, game, name, play_time, memo, invite, created_at) values (:id, :game, :name, :time, :memo, :invite, :now)")
                .param("id", id).param("game", game).param("name", name).param("time", time, Types.VARCHAR).param("memo", memo, Types.VARCHAR).param("invite", newInvite()).param("now", time(now))
                .update();
        addMember(id, accountId, now);
        if (boss != null) {
            insertBoss(id, boss, now);
        }
        return Result.OK;
    }

    /** 내가 참가할 수 있는 파티 (새로 만든 것부터. 너무 많으면 꽉 찬 것부터 뺀다). 나를 내보낸 파티는 빼고, 자리가 없는 파티는 그렇다고 적는다 */
    @Transactional(readOnly = true)
    public List<Open> open(String accountId) {
        String person = person(accountId);
        String listed = """
                select p.id from party p where not exists (select 1 from party_member m where m.party_id = p.id and m.account_id = :account)
                and not exists (select 1 from party_ban b where b.party_id = p.id and b.person = :person)
                order by case when (select count(*) from party_member f where f.party_id = p.id) >= %d then 1 else 0 end, p.created_at desc, p.id limit %d""".formatted(MAX_MEMBERS, MAX_OPEN);
        Map<String, List<PartyView.Member>> members = new LinkedHashMap<>();
        jdbc.sql("""
                        select m.party_id, m.id, a.name, a.username, a.avatar, a.discord_id from party_member m join account a on a.id = m.account_id
                        where m.party_id in (%s) order by m.joined_at, m.id""".formatted(listed))
                .param("account", accountId).param("person", person)
                .query(rs -> {
                    members.computeIfAbsent(rs.getString("party_id"), id -> new ArrayList<>()).add(new PartyView.Member(rs.getString("id"), rs.getString("name"),
                            rs.getString("username"), PartyView.Member.avatarUrl(rs.getString("discord_id"), rs.getString("avatar")), false));
                });
        Map<String, List<String>> bosses = new LinkedHashMap<>();
        jdbc.sql("select b.party_id, b.name from party_boss b where b.party_id in (%s) order by b.added_at, b.id".formatted(listed))
                .param("account", accountId).param("person", person)
                .query(rs -> {
                    bosses.computeIfAbsent(rs.getString("party_id"), id -> new ArrayList<>()).add(rs.getString("name"));
                });
        return jdbc.sql("select q.id, q.game, q.name, q.play_time, q.memo from party q where q.id in (%s) order by q.created_at desc, q.id".formatted(listed))
                .param("account", accountId).param("person", person)
                .query((rs, row) -> {
                    List<PartyView.Member> in = members.getOrDefault(rs.getString("id"), List.of());
                    return new Open(rs.getString("id"), rs.getString("game"), rs.getString("name"), rs.getString("play_time"), rs.getString("memo"), in, bosses.getOrDefault(rs.getString("id"), List.of()),
                            in.size() >= MAX_MEMBERS);
                })
                .list().stream().filter(party -> !party.members().isEmpty()).toList();
    }

    /** 참가한다. 이미 들어와 있으면 그대로 둔다. 나를 내보낸 파티는 없는 파티와 같다 */
    public Result join(String accountId, String partyId, Instant now) {
        if (!ID.matcher(partyId).matches() || memberCount(partyId) == 0 || banned(partyId, accountId)) {
            return Result.NOT_FOUND;
        }
        if (seat(partyId, accountId).isPresent()) {
            return Result.OK;
        }
        if (partyCount(accountId) >= MAX_PARTIES || memberCount(partyId) >= MAX_MEMBERS) {
            return Result.FULL;
        }
        try {
            addMember(partyId, accountId, now);
            return Result.OK;
        } catch (DataIntegrityViolationException gone) {
            // 그 사이 파티가 없어졌다
            return Result.NOT_FOUND;
        }
    }

    public Result rename(String accountId, String partyId, String name) {
        return asLeader(accountId, partyId, () -> jdbc.sql("update party set name = :name where id = :id").param("name", name).param("id", partyId).update());
    }

    /** 종합게임 파티의 게임 이름·시간·메모를 고친다. 시간·메모가 null이면 지운다 */
    public Result edit(String accountId, String partyId, String name, String time, String memo) {
        return asLeader(accountId, partyId, () -> jdbc.sql("update party set name = :name, play_time = :time, memo = :memo where id = :id")
                .param("name", name).param("time", time, Types.VARCHAR).param("memo", memo, Types.VARCHAR).param("id", partyId).update());
    }

    boolean isEtc(String partyId) {
        return jdbc.sql("select count(*) from party where id = :id and game = :etc").param("id", partyId).param("etc", ETC).query(Integer.class).single() > 0;
    }

    public Result delete(String accountId, String partyId) {
        return asLeader(accountId, partyId, () -> jdbc.sql("delete from party where id = :id").param("id", partyId).update());
    }

    /** 탈퇴하거나(자기 자신), 파티장이 내보낸다. 내보낸 사람은 그 파티에 다시 들어오지 못한다. 아무도 안 남으면 파티가 없어진다 */
    @Transactional
    public Result removeMember(String accountId, String partyId, String memberId) {
        Optional<Seat> mine = seat(partyId, accountId);
        if (mine.isEmpty() || !ID.matcher(memberId).matches()) {
            return Result.NOT_FOUND;
        }
        boolean self = mine.get().memberId().equals(memberId);
        if (!self && !mine.get().leader()) {
            return Result.NOT_LEADER;
        }
        Optional<String> out = self ? Optional.empty() : jdbc.sql("select account_id from party_member where id = :member and party_id = :party")
                .param("member", memberId).param("party", partyId).query(String.class).optional();
        if (out.isPresent()) {
            jdbc.sql("""
                            insert into party_ban (party_id, person) select id, cast(:person as varchar(64)) from party where id = :party on conflict do nothing""")
                    .param("person", person(out.get())).param("party", partyId).update();
            jdbc.sql("update party set invite = :invite where id = :id").param("invite", newInvite()).param("id", partyId).update();
        }
        jdbc.sql("delete from party_member where id = :member and party_id = :party").param("member", memberId).param("party", partyId).update();
        if (self) {
            jdbc.sql("delete from party where id = :id and not exists (select 1 from party_member where party_id = :id)").param("id", partyId).update();
        }
        return Result.OK;
    }

    /** 보스를 더한다 (이름이 같은 보스가 이미 있으면 그대로 둔다) */
    public Result addBoss(String accountId, String partyId, String name, String period, Instant now) {
        if (seat(partyId, accountId).isEmpty()) {
            return Result.NOT_FOUND;
        }
        List<String> names = jdbc.sql("select name from party_boss where party_id = :party").param("party", partyId).query(String.class).list();
        if (names.contains(name)) {
            return Result.OK;
        }
        if (names.size() >= MAX_BOSSES) {
            return Result.FULL;
        }
        try {
            insertBoss(partyId, new NewBoss(name, period), now);
            return Result.OK;
        } catch (DataIntegrityViolationException gone) {
            return Result.NOT_FOUND;
        }
    }

    public Result removeBoss(String accountId, String partyId, String bossId) {
        if (seat(partyId, accountId).isEmpty() || !ID.matcher(bossId).matches()) {
            return Result.NOT_FOUND;
        }
        // 다른 사람이 먼저 뺐으면 이미 바라던 대로다
        jdbc.sql("delete from party_boss where id = :boss and party_id = :party").param("boss", bossId).param("party", partyId).update();
        return Result.OK;
    }

    /** 이번 주(달)에 가는지 체크한다. 자기 것만 바꿀 수 있다 */
    public Result setGoing(String accountId, String partyId, String bossId, boolean on, Instant now) {
        Optional<Seat> mine = seat(partyId, accountId);
        Optional<LocalDate> cycle = mine.isEmpty() ? Optional.empty() : cycle(partyId, bossId, now);
        if (cycle.isEmpty()) {
            return Result.NOT_FOUND;
        }
        String member = mine.get().memberId();
        try {
            if (!on) {
                jdbc.sql("delete from party_check where boss_id = :boss and member_id = :member").param("boss", bossId).param("member", member).update();
            } else if (jdbc.sql("update party_check set cycle = :cycle where boss_id = :boss and member_id = :member")
                    .param("cycle", cycle.get()).param("boss", bossId).param("member", member).update() == 0) {
                jdbc.sql("insert into party_check (boss_id, member_id, cycle) values (:boss, :member, :cycle) on conflict do nothing")
                        .param("boss", bossId).param("member", member).param("cycle", cycle.get()).update();
            }
            return Result.OK;
        } catch (DataIntegrityViolationException gone) {
            // 그 사이 보스를 빼거나 파티에서 나갔다
            return Result.NOT_FOUND;
        }
    }

    /** 이번 주(달)에 잡았는지 적는다. 파티에 있으면 누구나 */
    public Result setCleared(String accountId, String partyId, String bossId, boolean on, Instant now) {
        Optional<LocalDate> cycle = seat(partyId, accountId).isEmpty() ? Optional.empty() : cycle(partyId, bossId, now);
        if (cycle.isEmpty()) {
            return Result.NOT_FOUND;
        }
        if (on) {
            jdbc.sql("update party_boss set cleared_on = :cycle where id = :boss").param("cycle", cycle.get()).param("boss", bossId).update();
        } else {
            jdbc.sql("update party_boss set cleared_on = null where id = :boss").param("boss", bossId).update();
        }
        return Result.OK;
    }

    private Result asLeader(String accountId, String partyId, Runnable action) {
        Optional<Seat> mine = seat(partyId, accountId);
        if (mine.isEmpty()) {
            return Result.NOT_FOUND;
        }
        if (!mine.get().leader()) {
            return Result.NOT_LEADER;
        }
        action.run();
        return Result.OK;
    }

    /** 이 계정이 이 파티에 들어와 있으면 그 자리. 가장 먼저 들어온 사람이 파티장이다 */
    private Optional<Seat> seat(String partyId, String accountId) {
        if (!ID.matcher(partyId).matches()) {
            return Optional.empty();
        }
        List<Map<String, Object>> members = jdbc.sql("select id, account_id from party_member where party_id = :party order by joined_at, id")
                .param("party", partyId).query().listOfRows();
        for (int i = 0; i < members.size(); i++) {
            if (accountId.equals(members.get(i).get("account_id"))) {
                return Optional.of(new Seat((String) members.get(i).get("id"), i == 0));
            }
        }
        return Optional.empty();
    }

    /** 이 보스의 지금 주(달)의 첫날. 이 파티에 없는 보스면 비어 있다 */
    private Optional<LocalDate> cycle(String partyId, String bossId, Instant now) {
        if (!ID.matcher(bossId).matches()) {
            return Optional.empty();
        }
        return jdbc.sql("select p.game, b.period from party_boss b join party p on p.id = b.party_id where b.id = :boss and b.party_id = :party")
                .param("boss", bossId).param("party", partyId)
                .query((rs, row) -> PartyCycle.at(now, rs.getString("game")).of(rs.getString("period")))
                .optional();
    }

    private boolean banned(String partyId, String accountId) {
        return jdbc.sql("select count(*) from party_ban where party_id = :party and person = :person").param("party", partyId).param("person", person(accountId))
                .query(Integer.class).single() > 0;
    }

    /** 계정을 지웠다가 다시 만들어도 같은 사람을 알아보는 값: 디스코드 계정 번호의 SHA-256 */
    private String person(String accountId) {
        return jdbc.sql("select discord_id from account where id = :id").param("id", accountId).query(String.class).optional().map(PartyStore::sha256).orElse("");
    }

    private static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 쓰지 않는 초대값. 예전 서버로 되돌렸을 때 그 서버의 초대 링크가 되므로 짐작할 수 없게 만든다 */
    private static String newInvite() {
        StringBuilder invite = new StringBuilder(20);
        for (int i = 0; i < 20; i++) {
            invite.append(INVITE_LETTERS.charAt(RANDOM.nextInt(INVITE_LETTERS.length())));
        }
        return invite.toString();
    }

    private void insertBoss(String partyId, NewBoss boss, Instant now) {
        jdbc.sql("insert into party_boss (id, party_id, name, period, added_at) values (:id, :party, :name, :period, :now) on conflict do nothing")
                .param("id", UUID.randomUUID().toString()).param("party", partyId).param("name", boss.name()).param("period", boss.period()).param("now", time(now))
                .update();
    }

    private void addMember(String partyId, String accountId, Instant now) {
        jdbc.sql("insert into party_member (id, party_id, account_id, joined_at) values (:id, :party, :account, :now) on conflict do nothing")
                .param("id", UUID.randomUUID().toString()).param("party", partyId).param("account", accountId).param("now", time(now))
                .update();
    }

    private int partyCount(String accountId) {
        return jdbc.sql("select count(*) from party_member where account_id = :account").param("account", accountId).query(Integer.class).single();
    }

    private int memberCount(String partyId) {
        return jdbc.sql("select count(*) from party_member where party_id = :party").param("party", partyId).query(Integer.class).single();
    }

    private static OffsetDateTime time(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
