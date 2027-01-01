package io.github.mb8019.warpluck.silverpalace;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import io.github.mb8019.warpluck.silverpalace.SilverPalaceRewardList.Reward;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** 기한이 적힌 실버 팰리스 보상 (유튜브 페이지에서 밀려나고 서버를 다시 켜도 기한까지 지킨다) */
@Component
public class SilverPalaceRewardStore {

    private static final int BODY_MAX = 8000;

    private final JdbcClient jdbc;

    public SilverPalaceRewardStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** 아직 끝나지 않은 것 (끝이 먼 것부터). 읽지 못하는 줄은 뺀다 */
    List<Reward> load(Instant now) {
        List<Reward> out = new ArrayList<>();
        for (String body : jdbc.sql("select body from silverpalace_reward where ends_at > :now order by ends_at desc, post_id")
                .param("now", now.atOffset(ZoneOffset.UTC)).query(String.class).list()) {
            try {
                Reward reward = JsonMapper.shared().readValue(body, Reward.class);
                if (reward != null && reward.id() != null && reward.until() != null && reward.items() != null && reward.codes() != null) {
                    out.add(reward);
                }
            } catch (JacksonException e) {
                // 모양이 바뀌기 전에 적은 줄: 다음에 페이지에서 다시 읽는다
            }
        }
        return out;
    }

    /** 지금 목록으로 맞춘다: 기한이 있는 것을 적고, 목록에 없는 것과 끝난 것은 지운다 */
    void save(List<Reward> rewards, Instant now) {
        List<String> keep = new ArrayList<>();
        for (Reward reward : rewards) {
            if (reward.until() == null || !reward.until().isAfter(now)) {
                continue;
            }
            String body = JsonMapper.shared().writeValueAsString(reward);
            if (body.length() > BODY_MAX) {
                continue;
            }
            keep.add(reward.id());
            int changed = jdbc.sql("update silverpalace_reward set body = :body, ends_at = :end where post_id = :id")
                    .param("body", body).param("end", reward.until().atOffset(ZoneOffset.UTC)).param("id", reward.id()).update();
            if (changed == 0) {
                jdbc.sql("insert into silverpalace_reward (post_id, body, ends_at) values (:id, :body, :end) on conflict do nothing")
                        .param("id", reward.id()).param("body", body).param("end", reward.until().atOffset(ZoneOffset.UTC)).update();
            }
        }
        for (String id : jdbc.sql("select post_id from silverpalace_reward").query(String.class).list()) {
            if (!keep.contains(id)) {
                jdbc.sql("delete from silverpalace_reward where post_id = :id").param("id", id).update();
            }
        }
    }
}
