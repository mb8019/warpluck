package io.github.mb8019.warpluck.notify;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** 이미 디스코드로 알린 코드 (게임별). DB에 두어서 서버를 다시 켜도 같은 코드를 또 알리지 않는다 */
@Component
public class NotifiedCodes {

    private final JdbcClient jdbc;

    public NotifiedCodes(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * "게임:코드" 모양의 열쇠들
     *
     * @param notified 새 코드로 알린 코드
     * @param reminded 그중 마감 알림까지 보낸 코드
     */
    record Sent(Set<String> notified, Set<String> reminded) {
    }

    Sent sent() {
        Set<String> notified = new HashSet<>();
        Set<String> reminded = new HashSet<>();
        jdbc.sql("select game, code, reminded_at is not null as reminded from notified_code").query((RowCallbackHandler) row -> {
            String key = key(row.getString("game"), row.getString("code"));
            notified.add(key);
            if (row.getBoolean("reminded")) {
                reminded.add(key);
            }
        });
        return new Sent(notified, reminded);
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

    /** 마감 알림을 보낸 것으로 적는다 (알린 코드에만, 처음 한 번만) */
    void remind(String game, Collection<String> codes, Instant now) {
        OffsetDateTime at = now.atOffset(ZoneOffset.UTC);
        for (String code : codes) {
            jdbc.sql("update notified_code set reminded_at = :at where game = :game and code = :code and reminded_at is null")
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
