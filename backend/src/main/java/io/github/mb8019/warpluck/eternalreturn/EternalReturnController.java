package io.github.mb8019.warpluck.eternalreturn;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.github.mb8019.warpluck.codes.RedeemCodes;
import io.github.mb8019.warpluck.config.UserFacingException;

/** 이터널 리턴 (받아 둔 것만 돌려준다) */
@RestController
@RequestMapping("/api/eternalreturn")
public class EternalReturnController {

    private final EternalReturnCouponService coupons;
    private final EternalReturnProperties properties;

    public EternalReturnController(EternalReturnCouponService coupons, EternalReturnProperties properties) {
        this.coupons = coupons;
        this.properties = properties;
    }

    /** 지금 쓸 수 있는 쿠폰 (공식 공지에서 읽어 둔 목록) */
    @GetMapping("/codes")
    public RedeemCodes codes() {
        if (!properties.enabled()) {
            throw new UserFacingException(HttpStatus.SERVICE_UNAVAILABLE, "지금은 이터널 리턴 쿠폰을 볼 수 없어요.");
        }
        return coupons.codesForPage();
    }
}
