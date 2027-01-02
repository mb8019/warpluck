package io.github.mb8019.warpluck.party;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** 보스 파티의 저장. 누가 무엇을 해도 되는지도 여기서 본다: 파티에 들어와 있지 않으면 아무것도 바꾸지 못한다 */
@Repository
public class PartyStore {

    static final String WEEK = "week";
    static final String MONTH = "month";
    /** 계정 하나가 들어가 있을 수 있는 파티 수 */
    static final int MAX_PARTIES = 10;
    static final int MAX_MEMBERS = 12;
    static final int MAX_BOSSES = 40;
    static final int MAX_PARTY_NAME = 20;
    static final int MAX_BOSS_NAME = 30;

    private static final Pattern ID = Pattern.compile("[0-9a-f-]{36}");
    /** 게임 이름의 모양 (화면이 쓰는 이름: maplestory, starrail …). 어떤 게임이 있는지는 화면만 안다 */
    private static final Pattern GAME = Pattern.compile("[a-z]{2,20}");
    private static final Pattern INVITE = Pattern.compile("[a-z2-9]{20}");
    /** 헷갈리는 글자(l·o·0·1)를 뺀 32글자: 20글자면 100비트라 맞혀서 들어올 수 없다 */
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
     * 초대 링크를 연 사람에게 들어가기 전에 보여 주는 것 (누가 있는지는 들어간 뒤에 보인다).
     *
     * @param joined 이미 들어와 있는지
     */
    public record Invited(String game, String name, int members, boolean joined) {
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

    static String newInvite() {
        StringBuilder invite = new StringBuilder(20);
        for (int i = 0; i < 20; i++) {
            invite.append(INVITE_LETTERS.charAt(RANDOM.nextInt(INVITE_LETTERS.length())));
        }
        return invite.toString();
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
                        select p.id, p.game, p.name, p.invite from party p join party_member m on m.party_id = p.id
                        where m.account_id = :account order by m.joined_at, p.id""")
                .param("account", accountId)
                .query((rs, row) -> {
                    PartyCycle cycle = PartyCycle.at(now, rs.getString("game"));
                    return new PartyView(rs.getString("id"), rs.getString("game"), rs.getString("name"), rs.getString("invite"), cycle.weekEnds(), cycle.monthEnds(),
                            members.getOrDefault(rs.getString("id"), List.of()), bosses.getOrDefault(rs.getString("id"), List.of()));
                })
                .list();
    }

    @Transactional
    public Result create(String accountId, String game, String name, Instant now) {
        if (partyCount(accountId) >= MAX_PARTIES) {
            return Result.FULL;
        }
        String id = UUID.randomUUID().toString();
        jdbc.sql("insert into party (id, game, name, invite, created_at) values (:id, :game, :name, :invite, :now)")
                .param("id", id).param("game", game).param("name", name).param("invite", newInvite()).param("now", time(now))
                .update();
        addMember(id, accountId, now);
        return Result.OK;
    }

    public Optional<Invited> invited(String accountId, String invite) {
        return partyOf(invite).flatMap(id -> jdbc.sql("select game, name from party where id = :id").param("id", id)
                .query((rs, row) -> new Invited(rs.getString("game"), rs.getString("name"), memberCount(id), seat(id, accountId).isPresent()))
                .optional());
    }

    /** 초대 링크로 들어간다. 이미 들어와 있으면 그대로 둔다 */
    public Result join(String accountId, String invite, Instant now) {
        Optional<String> party = partyOf(invite);
        if (party.isEmpty()) {
            return Result.NOT_FOUND;
        }
        if (seat(party.get(), accountId).isPresent()) {
            return Result.OK;
        }
        if (partyCount(accountId) >= MAX_PARTIES || memberCount(party.get()) >= MAX_MEMBERS) {
            return Result.FULL;
        }
        try {
            addMember(party.get(), accountId, now);
            return Result.OK;
        } catch (DataIntegrityViolationException gone) {
            // 그 사이 파티가 없어졌다
            return Result.NOT_FOUND;
        }
    }

    public Result rename(String accountId, String partyId, String name) {
        return asLeader(accountId, partyId, () -> jdbc.sql("update party set name = :name where id = :id").param("name", name).param("id", partyId).update());
    }

    /** 초대 링크를 새로 만든다 (예전 링크로는 더 들어올 수 없다) */
    public Result renewInvite(String accountId, String partyId) {
        return asLeader(accountId, partyId, () -> changeInvite(partyId));
    }

    public Result delete(String accountId, String partyId) {
        return asLeader(accountId, partyId, () -> jdbc.sql("delete from party where id = :id").param("id", partyId).update());
    }

    /** 나가거나(자기 자신), 파티장이 내보낸다. 내보내면 초대 링크도 새로 만든다 (그 링크로 바로 다시 들어오지 못하게). 아무도 안 남으면 파티가 없어진다 */
    public Result removeMember(String accountId, String partyId, String memberId) {
        Optional<Seat> mine = seat(partyId, accountId);
        if (mine.isEmpty() || !ID.matcher(memberId).matches()) {
            return Result.NOT_FOUND;
        }
        boolean self = mine.get().memberId().equals(memberId);
        if (!self && !mine.get().leader()) {
            return Result.NOT_LEADER;
        }
        int removed = jdbc.sql("delete from party_member where id = :member and party_id = :party").param("member", memberId).param("party", partyId).update();
        if (self) {
            jdbc.sql("delete from party where id = :id and not exists (select 1 from party_member where party_id = :id)").param("id", partyId).update();
        } else if (removed > 0) {
            changeInvite(partyId);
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
            jdbc.sql("insert into party_boss (id, party_id, name, period, added_at) values (:id, :party, :name, :period, :now) on conflict do nothing")
                    .param("id", UUID.randomUUID().toString()).param("party", partyId).param("name", name).param("period", period).param("now", time(now))
                    .update();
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

    private Optional<String> partyOf(String invite) {
        if (invite == null || !INVITE.matcher(invite).matches()) {
            return Optional.empty();
        }
        return jdbc.sql("select id from party where invite = :invite").param("invite", invite).query(String.class).optional();
    }

    private void changeInvite(String partyId) {
        jdbc.sql("update party set invite = :invite where id = :id").param("invite", newInvite()).param("id", partyId).update();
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
