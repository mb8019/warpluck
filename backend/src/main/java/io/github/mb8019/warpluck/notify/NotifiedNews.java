package io.github.mb8019.warpluck.notify;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.Set;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** 이미 알린(또는 처음 켤 때 있던) 소식 (출처별). DB에 두어서 서버를 다시 켜도 같은 소식을 또 알리지 않는다 */
@Component
public class NotifiedNews {

    private final JdbcClient jdbc;

    public NotifiedNews(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Set<String> seen(String source) {
        return new HashSet<>(jdbc.sql("select item_id from notified_news where source = :source")
                .param("source", source)
                .query(String.class)
                .list());
    }

    void add(String source, String itemId, Instant now) {
        jdbc.sql("insert into notified_news (source, item_id, notified_at) values (:source, :id, :at) on conflict do nothing")
                .param("source", source)
                .param("id", itemId)
                .param("at", now.atOffset(ZoneOffset.UTC))
                .update();
    }
}
