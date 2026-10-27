package io.github.mb8019.warpluck.notify;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** 이미 디스코드로 알린 코드 (게임별). DB에 두어서 서버를 다시 켜도 같은 코드를 또 알리지 않는다 */
@Component
public class NotifiedCodes {

    private final JdbcClient jdbc;

    public NotifiedCodes(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** "게임:코드" 모양의 열쇠들 */
    Set<String> keys() {
        return new HashSet<>(jdbc.sql("select game, code from notified_code")
                .query((row, n) -> key(row.getString("game"), row.getString("code")))
                .list());
    }

    void add(String game, Collection<String> codes, Instant now) {
        OffsetDateTime at = now.atOffset(ZoneOffset.UTC);
        for (String code : codes) {
            jdbc.sql("insert into notified_code (game, code, notified_at) values (:game, :code, :at) on conflict do nothing")
                    .param("game", game)
                    .param("code", code)
                    .param("at", at)
                    .update();
        }
    }

    static String key(String game, String code) {
        return game + ":" + code;
    }
}
