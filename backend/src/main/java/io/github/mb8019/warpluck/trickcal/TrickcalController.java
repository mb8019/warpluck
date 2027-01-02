package io.github.mb8019.warpluck.trickcal;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.github.mb8019.warpluck.codes.RedeemCodes;
import io.github.mb8019.warpluck.config.UserFacingException;

/** 트릭컬 리바이브 (받아 둔 것만 돌려준다) */
@RestController
@RequestMapping("/api/trickcal")
public class TrickcalController {

    private final TrickcalCouponService coupons;
    private final TrickcalProperties properties;

    public TrickcalController(TrickcalCouponService coupons, TrickcalProperties properties) {
        this.coupons = coupons;
        this.properties = properties;
    }

    /** 지금 쓸 수 있는 쿠폰 (공식 유튜브 게시물에서 읽어 둔 목록) */
    @GetMapping("/codes")
    public RedeemCodes codes() {
        if (!properties.enabled()) {
            throw new UserFacingException(HttpStatus.SERVICE_UNAVAILABLE, "지금은 트릭컬 쿠폰을 볼 수 없어요.");
        }
        return coupons.codes();
    }
}
