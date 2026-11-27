package io.github.mb8019.warpluck.health;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** 받아 오지 못하고 있는 목록의 기록 (언제부터, 알렸는지). DB에 두어서 서버를 다시 켜도 이어서 센다 */
@Component
public class FeedOutages {

    /**
     * @param since     못 받는 것을 처음 본 때
     * @param alertedAt 디스코드로 알린 때 (아직 알리지 않았으면 null)
     */
    public record Outage(Instant since, Instant alertedAt) {
    }

    private final JdbcClient jdbc;

    public FeedOutages(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** 목록 이름 → 기록 */
    Map<String, Outage> all() {
        Map<String, Outage> out = new HashMap<>();
        jdbc.sql("select feed_id, since, alerted_at from feed_outage").query((rs, row) -> {
            OffsetDateTime alerted = rs.getObject("alerted_at", OffsetDateTime.class);
            out.put(rs.getString("feed_id"), new Outage(rs.getObject("since", OffsetDateTime.class).toInstant(), alerted == null ? null : alerted.toInstant()));
            return null;
        }).list();
        return out;
    }

    /** 못 받기 시작한 목록을 적는다 (이미 적혀 있으면 그대로 둔다) */
    void start(String feedId, Instant since) {
        jdbc.sql("insert into feed_outage (feed_id, since) values (:id, :since) on conflict do nothing")
                .param("id", feedId)
                .param("since", since.atOffset(ZoneOffset.UTC))
                .update();
    }

    void alerted(Collection<String> feedIds, Instant at) {
        for (String id : feedIds) {
            jdbc.sql("update feed_outage set alerted_at = :at where feed_id = :id")
                    .param("at", at.atOffset(ZoneOffset.UTC))
                    .param("id", id)
                    .update();
        }
    }

    void clear(Collection<String> feedIds) {
        for (String id : feedIds) {
            jdbc.sql("delete from feed_outage where feed_id = :id").param("id", id).update();
        }
    }
}
