package io.github.mb8019.warpluck.broadcast;

import io.github.mb8019.warpluck.notify.YoutubeFeed;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * 특별방송으로 고른 유튜브 영상을 DB에 적어 둔다. 서버를 다시 켜도(업데이트할 때마다 다시 켜진다) RSS에서 밀려난 지난 방송과
 * 이미 읽은 방송 시작 시각을 잊지 않게 한다
 */
@Component
public class BroadcastVideos {

    /**
     * 적어 둔 영상 하나
     *
     * @param startsAt 방송 시작 시각 (아직 읽지 못했으면 null)
     * @param seenAt   채널 목록에서 마지막으로 본 때
     */
    record Row(String source, YoutubeFeed.Video video, Instant startsAt, Instant seenAt) {
    }

    private static final int MAX_TITLE = 400;

    private final JdbcClient jdbc;

    public BroadcastVideos(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<Row> all() {
        return jdbc.sql("select source, video_id, title, published, starts_at, seen_at from broadcast_video")
                .query((rs, n) -> new Row(rs.getString("source"),
                        new YoutubeFeed.Video(rs.getString("video_id"), rs.getString("title"), instant(rs.getObject("published", OffsetDateTime.class)), false, null),
                        instant(rs.getObject("starts_at", OffsetDateTime.class)),
                        instant(rs.getObject("seen_at", OffsetDateTime.class))))
                .list();
    }

    /** 영상을 적거나, 이미 있으면 제목과 마지막으로 본 때를 고친다 (읽어 둔 시작 시각은 그대로) */
    void save(String source, YoutubeFeed.Video video, Instant seenAt) {
        String title = video.title().length() > MAX_TITLE ? video.title().substring(0, MAX_TITLE) : video.title();
        int updated = jdbc.sql("update broadcast_video set title = :title, published = :published, seen_at = :seen where source = :source and video_id = :id")
                .param("title", title)
                .param("published", video.published().atOffset(ZoneOffset.UTC))
                .param("seen", seenAt.atOffset(ZoneOffset.UTC))
                .param("source", source)
                .param("id", video.id())
                .update();
        if (updated == 0) {
            jdbc.sql("insert into broadcast_video (source, video_id, title, published, seen_at) values (:source, :id, :title, :published, :seen) "
                            + "on conflict do nothing")
                    .param("source", source)
                    .param("id", video.id())
                    .param("title", title)
                    .param("published", video.published().atOffset(ZoneOffset.UTC))
                    .param("seen", seenAt.atOffset(ZoneOffset.UTC))
                    .update();
        }
    }

    /** 영상 페이지에서 읽은 방송 시작 시각 */
    void start(String videoId, Instant startsAt) {
        jdbc.sql("update broadcast_video set starts_at = :start where video_id = :id")
                .param("start", startsAt.atOffset(ZoneOffset.UTC))
                .param("id", videoId)
                .update();
    }

    void forget(String source, String videoId) {
        jdbc.sql("delete from broadcast_video where source = :source and video_id = :id")
                .param("source", source)
                .param("id", videoId)
                .update();
    }

    private static Instant instant(OffsetDateTime time) {
        return time == null ? null : time.toInstant();
    }
}
