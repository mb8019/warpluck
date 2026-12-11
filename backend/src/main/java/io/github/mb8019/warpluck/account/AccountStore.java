package io.github.mb8019.warpluck.account;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * 로그인한 계정과 그 계정에 묶어 둔 것(로그인한 브라우저, 리딤코드 사용완료 표시, UID).
 * 문장마다 따로 끝낸다(트랜잭션으로 묶지 않는다): 같은 표시를 두 탭에서 동시에 바꿔도 "이미 있으면 넘어가기"로 꼬이지 않는다
 */
@Repository
public class AccountStore {

    /** 게임 이름의 모양 (화면이 쓰는 이름: genshin, bluearchive, eternalreturn …) */
    static final Pattern GAME = Pattern.compile("[a-z]{2,20}");
    /** 코드로 볼 수 있는 글: 빈칸·제어 문자 없는 1~60자 (널 문자나 짝 잃은 글자는 DB가 받지 못한다) */
    static final Pattern CODE = Pattern.compile("[^\\s\\p{C}]{1,60}");
    /** 게임마다 기억하는 코드 수 (오래된 것부터 버린다. 화면과 같다) */
    static final int MAX_CODES_PER_GAME = 200;
    /** 계정 하나가 표시를 둘 수 있는 게임 수 */
    static final int MAX_GAMES = 20;
    /** 계정 하나에 넣어 둘 수 있는 UID 수 */
    public static final int MAX_PLAYERS = 50;
    /** 계정 하나가 로그인해 둘 수 있는 브라우저 수 (넘으면 오래된 것부터 로그아웃된다) */
    static final int MAX_SESSIONS = 10;

    private final JdbcClient jdbc;

    public AccountStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** 디스코드 계정으로 들어온 사람의 계정을 찾거나 만든다. 이름은 들어올 때마다 디스코드의 지금 이름으로 바꾼다 */
    public Account login(String discordId, String name, Instant now) {
        jdbc.sql("insert into account (id, discord_id, name, created_at, last_login_at) values (:id, :discord, :name, :now, :now) on conflict do nothing")
                .param("id", UUID.randomUUID().toString()).param("discord", discordId).param("name", name).param("now", time(now))
                .update();
        jdbc.sql("update account set name = :name, last_login_at = :now where discord_id = :discord")
                .param("name", name).param("now", time(now)).param("discord", discordId)
                .update();
        return jdbc.sql("select id, name from account where discord_id = :discord").param("discord", discordId)
                .query((rs, row) -> new Account(rs.getString("id"), rs.getString("name")))
                .single();
    }

    /** 로그인한 브라우저를 적는다. 기한이 지난 것은 지우고, 한 계정에 너무 많으면 오래된 것부터 지운다 */
    public void addSession(String accountId, String tokenHash, Instant now, Instant expiresAt) {
        jdbc.sql("delete from account_session where expires_at <= :now").param("now", time(now)).update();
        jdbc.sql("insert into account_session (token_hash, account_id, created_at, expires_at) values (:hash, :account, :now, :expires)")
                .param("hash", tokenHash).param("account", accountId).param("now", time(now)).param("expires", time(expiresAt))
                .update();
        List<String> hashes = jdbc.sql("select token_hash from account_session where account_id = :account order by created_at desc, token_hash")
                .param("account", accountId).query(String.class).list();
        for (String old : hashes.subList(Math.min(hashes.size(), MAX_SESSIONS), hashes.size())) {
            deleteSession(old);
        }
    }

    public Optional<Account> bySession(String tokenHash, Instant now) {
        return jdbc.sql("""
                        select a.id, a.name from account_session s join account a on a.id = s.account_id
                        where s.token_hash = :hash and s.expires_at > :now""")
                .param("hash", tokenHash).param("now", time(now))
                .query((rs, row) -> new Account(rs.getString("id"), rs.getString("name")))
                .optional();
    }

    public void deleteSession(String tokenHash) {
        jdbc.sql("delete from account_session where token_hash = :hash").param("hash", tokenHash).update();
    }

    /** 계정을 지운다. 로그인한 브라우저, 사용완료 표시, 넣어 둔 UID 목록이 같이 지워진다 (UID로 저장한 기록 자체는 남는다) */
    public void delete(String accountId) {
        jdbc.sql("delete from account where id = :id").param("id", accountId).update();
    }

    /** 게임 → 쓴 코드 (체크한 순서) */
    public Map<String, List<String>> usedCodes(String accountId) {
        Map<String, List<String>> used = new LinkedHashMap<>();
        jdbc.sql("select game, code from account_used_code where account_id = :account order by game, used_at, code")
                .param("account", accountId)
                .query((rs, row) -> used.computeIfAbsent(rs.getString("game"), game -> new ArrayList<>()).add(rs.getString("code")))
                .list();
        return used;
    }

    /** 코드 하나의 표시를 켜거나 끈다. 다시 켜면 가장 나중에 체크한 것이 된다. 받을 수 없는 값이면 false */
    public boolean setUsed(String accountId, String game, String code, boolean on, Instant now) {
        if (!valid(game, code)) {
            return false;
        }
        jdbc.sql("delete from account_used_code where account_id = :account and game = :game and code = :code")
                .param("account", accountId).param("game", game).param("code", code)
                .update();
        if (on) {
            if (!hasRoom(accountId, game)) {
                return false;
            }
            insertUsed(accountId, game, code, now);
            trim(accountId, game);
        }
        return true;
    }

    /**
     * 브라우저에 있던 표시를 계정의 표시에 더한다 (처음 로그인했을 때). 이미 있는 것은 그대로 두고 없는 것만 뒤에 붙인다.
     * 모양이 틀린 것은 말없이 뺀다
     */
    public void mergeUsed(String accountId, Map<String, List<String>> local, Instant now) {
        Map<String, List<String>> existing = usedCodes(accountId);
        long offset = 0;
        for (Map.Entry<String, List<String>> entry : local.entrySet()) {
            String game = entry.getKey();
            if (game == null || entry.getValue() == null || !GAME.matcher(game).matches()) {
                continue;
            }
            if (!existing.containsKey(game) && existing.size() >= MAX_GAMES) {
                continue;
            }
            Set<String> have = new LinkedHashSet<>(existing.getOrDefault(game, List.of()));
            List<String> codes = entry.getValue();
            // 브라우저가 기억하는 수보다 많이 보냈으면 최근 것만 본다
            boolean added = false;
            for (String code : codes.subList(Math.max(0, codes.size() - MAX_CODES_PER_GAME), codes.size())) {
                if (code != null && CODE.matcher(code).matches() && have.add(code)) {
                    // 보낸 순서가 체크한 순서로 남게 1마이크로초씩 띄운다
                    insertUsed(accountId, game, code, now.plusNanos(1_000 * offset++));
                    added = true;
                }
            }
            if (added) {
                existing.put(game, List.copyOf(have));
                trim(accountId, game);
            }
        }
    }

    private static boolean valid(String game, String code) {
        return game != null && code != null && GAME.matcher(game).matches() && CODE.matcher(code).matches();
    }

    /** 새 게임의 표시를 둘 자리가 있는지 (이미 표시가 있는 게임이면 언제나 된다) */
    private boolean hasRoom(String accountId, String game) {
        List<String> games = jdbc.sql("select distinct game from account_used_code where account_id = :account")
                .param("account", accountId).query(String.class).list();
        return games.contains(game) || games.size() < MAX_GAMES;
    }

    private void insertUsed(String accountId, String game, String code, Instant at) {
        jdbc.sql("insert into account_used_code (account_id, game, code, used_at) values (:account, :game, :code, :at) on conflict do nothing")
                .param("account", accountId).param("game", game).param("code", code).param("at", time(at))
                .update();
    }

    /** 한 게임에 기억하는 수를 넘으면 오래된 것부터 지운다 */
    private void trim(String accountId, String game) {
        List<String> codes = jdbc.sql("select code from account_used_code where account_id = :account and game = :game order by used_at desc, code desc")
                .param("account", accountId).param("game", game).query(String.class).list();
        if (codes.size() > MAX_CODES_PER_GAME) {
            jdbc.sql("delete from account_used_code where account_id = :account and game = :game and code in (:codes)")
                    .param("account", accountId).param("game", game).param("codes", codes.subList(MAX_CODES_PER_GAME, codes.size()))
                    .update();
        }
    }

    /** 계정에 넣어 둔 UID (넣은 순서). 저장한 기록이 지워진 UID는 외래 키로 같이 빠져 있다 */
    public List<AccountPlayer> players(String accountId) {
        return jdbc.sql("""
                        select p.game, p.uid, p.memo, p.updated_at,
                               (select count(*) from gacha_record r where r.game = p.game and r.uid = p.uid) as records
                        from account_player ap join player p on p.game = ap.game and p.uid = ap.uid
                        where ap.account_id = :account
                        order by ap.added_at, ap.game, ap.uid""")
                .param("account", accountId)
                .query((rs, row) -> new AccountPlayer(rs.getString("game"), rs.getString("uid"), rs.getString("memo"),
                        rs.getObject("updated_at", OffsetDateTime.class).toInstant(), rs.getInt("records")))
                .list();
    }

    public boolean owns(String accountId, String game, String uid) {
        return jdbc.sql("select count(*) from account_player where account_id = :account and game = :game and uid = :uid")
                .param("account", accountId).param("game", game).param("uid", uid)
                .query(Integer.class).single() > 0;
    }

    /**
     * 저장된 UID를 계정에 넣는다. 이미 넣었으면 그대로 둔다.
     *
     * @return 넣었거나 이미 있으면 true. 저장된 기록이 없는 UID거나 자리가 없으면 false
     */
    public boolean addPlayer(String accountId, String game, String uid, Instant now) {
        if (owns(accountId, game, uid)) {
            return true;
        }
        int count = jdbc.sql("select count(*) from account_player where account_id = :account").param("account", accountId).query(Integer.class).single();
        if (count >= MAX_PLAYERS) {
            return false;
        }
        // 저장된 계정일 때만 넣는다 (그 사이 저장 기록을 지웠으면 넣지 않는다: 외래 키 오류 대신 0줄)
        jdbc.sql("""
                        insert into account_player (account_id, game, uid, added_at)
                        select :account, p.game, p.uid, :now from player p where p.game = :game and p.uid = :uid
                        on conflict do nothing""")
                .param("account", accountId).param("game", game).param("uid", uid).param("now", time(now))
                .update();
        return owns(accountId, game, uid);
    }

    public boolean removePlayer(String accountId, String game, String uid) {
        return jdbc.sql("delete from account_player where account_id = :account and game = :game and uid = :uid")
                .param("account", accountId).param("game", game).param("uid", uid)
                .update() > 0;
    }

    /** 시간대를 붙여 저장한다 (서버 시간대가 바뀌어도 같은 순간으로 읽힌다) */
    private static OffsetDateTime time(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
