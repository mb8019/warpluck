package io.github.mb8019.warpluck.silverpalace;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.github.mb8019.warpluck.codes.RedeemCodes;
import io.github.mb8019.warpluck.config.UserFacingException;

/** 실버 팰리스 */
@RestController
@RequestMapping("/api/silverpalace")
public class SilverPalaceController {

    private final SilverPalaceCodeService codes;
    private final SilverPalaceProperties properties;

    public SilverPalaceController(SilverPalaceCodeService codes, SilverPalaceProperties properties) {
        this.codes = codes;
        this.properties = properties;
    }

    /** 지금 쓸 수 있는 리딤코드 (공식 공지로 확인해 넣어 둔 목록) */
    @GetMapping("/codes")
    public RedeemCodes codes() {
        if (!properties.enabled()) {
            throw new UserFacingException(HttpStatus.SERVICE_UNAVAILABLE, "지금은 실버 팰리스 리딤코드를 볼 수 없어요.");
        }
        return codes.codesForPage();
    }
}
