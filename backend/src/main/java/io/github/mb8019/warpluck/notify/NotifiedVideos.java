package io.github.mb8019.warpluck.notify;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** 이미 알린(또는 처음 켤 때 있던) 유튜브 영상 (채널별). DB에 두어서 서버를 다시 켜도 같은 영상을 또 알리지 않는다 */
@Component
public class NotifiedVideos {

    private final JdbcClient jdbc;

    public NotifiedVideos(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Set<String> seen(String channel) {
        return new HashSet<>(jdbc.sql("select video_id from notified_video where channel = :channel")
                .param("channel", channel)
                .query(String.class)
                .list());
    }

    void add(String channel, Collection<String> videoIds, Instant now) {
        OffsetDateTime at = now.atOffset(ZoneOffset.UTC);
        for (String id : videoIds) {
            jdbc.sql("insert into notified_video (channel, video_id, notified_at) values (:channel, :id, :at) on conflict do nothing")
                    .param("channel", channel)
                    .param("id", id)
                    .param("at", at)
                    .update();
        }
    }
}
