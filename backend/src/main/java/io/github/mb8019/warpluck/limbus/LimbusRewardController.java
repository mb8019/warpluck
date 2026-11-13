package io.github.mb8019.warpluck.limbus;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.github.mb8019.warpluck.config.UserFacingException;

/** 림버스 컴퍼니 우편 보상 (받아 둔 것만 돌려준다) */
@RestController
@RequestMapping("/api/limbus")
public class LimbusRewardController {

    private final LimbusRewardService service;
    private final LimbusRewardProperties properties;

    public LimbusRewardController(LimbusRewardService service, LimbusRewardProperties properties) {
        this.service = service;
        this.properties = properties;
    }

    @GetMapping("/rewards")
    public LimbusRewardList rewards() {
        if (!properties.enabled()) {
            throw new UserFacingException(HttpStatus.SERVICE_UNAVAILABLE, "지금은 림버스 컴퍼니 우편 보상을 볼 수 없어요.");
        }
        return service.rewards();
    }
}
