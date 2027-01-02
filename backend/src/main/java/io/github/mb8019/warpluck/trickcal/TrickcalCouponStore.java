package io.github.mb8019.warpluck.trickcal;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import io.github.mb8019.warpluck.trickcal.TrickcalCoupons.Coupon;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** 읽어 둔 트릭컬 쿠폰 (V17). 글이 유튜브 페이지에서 밀려난 뒤 서버를 다시 켜도 기한까지 남게 한다 */
@Component
public class TrickcalCouponStore {

    private static final int BODY_MAX = 8000;

    private final JdbcClient jdbc;

    public TrickcalCouponStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** 아직 끝나지 않은 것 (새로 올라온 것부터). 읽지 못하는 줄은 뺀다 */
    List<Coupon> load(Instant now) {
        List<Coupon> out = new ArrayList<>();
        for (String body : jdbc.sql("select body from trickcal_coupon where ends_at > :now order by code")
                .param("now", now.atOffset(ZoneOffset.UTC)).query(String.class).list()) {
            try {
                Coupon coupon = JsonMapper.shared().readValue(body, Coupon.class);
                if (coupon != null && coupon.code() != null && coupon.postId() != null && coupon.url() != null) {
                    out.add(coupon);
                }
            } catch (JacksonException e) {
                // 모양이 바뀌기 전에 적은 줄: 다음에 페이지에서 다시 읽는다
            }
        }
        return TrickcalCouponService.newestFirst(out);
    }

    /** 적어 둔 쿠폰을 마지막으로 확인한 때. 적어 둔 것이 없으면 null */
    Instant checkedAt() {
        return jdbc.sql("select max(checked_at) from trickcal_coupon").query((row, n) -> row.getObject(1, OffsetDateTime.class)).list().stream()
                .filter(Objects::nonNull).map(OffsetDateTime::toInstant).findFirst().orElse(null);
    }

    /** 지금 목록으로 맞춘다: 목록에 없는 것과 끝난 것은 지운다 */
    void save(List<Coupon> coupons, Instant now) {
        List<String> keep = new ArrayList<>();
        for (Coupon coupon : coupons) {
            String body = JsonMapper.shared().writeValueAsString(coupon);
            if (!coupon.until().isAfter(now) || body.length() > BODY_MAX) {
                continue;
            }
            keep.add(coupon.code());
            int changed = jdbc.sql("update trickcal_coupon set body = :body, ends_at = :end, checked_at = :now where code = :code")
                    .param("body", body).param("end", coupon.until().atOffset(ZoneOffset.UTC)).param("now", now.atOffset(ZoneOffset.UTC)).param("code", coupon.code()).update();
            if (changed == 0) {
                jdbc.sql("insert into trickcal_coupon (code, body, ends_at, checked_at) values (:code, :body, :end, :now) on conflict do nothing")
                        .param("code", coupon.code()).param("body", body).param("end", coupon.until().atOffset(ZoneOffset.UTC)).param("now", now.atOffset(ZoneOffset.UTC)).update();
            }
        }
        for (String code : jdbc.sql("select code from trickcal_coupon").query(String.class).list()) {
            if (!keep.contains(code)) {
                jdbc.sql("delete from trickcal_coupon where code = :code").param("code", code).update();
            }
        }
    }
}
