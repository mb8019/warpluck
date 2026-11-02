package io.github.mb8019.warpluck.bluearchive;

import java.time.Duration;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.github.mb8019.warpluck.codes.RedeemCodes;
import io.github.mb8019.warpluck.config.FixedWindowRateLimiter;
import io.github.mb8019.warpluck.config.UserFacingException;

/** 블루 아카이브(한국 서버): 기록 API가 없어서 다른 게임과 따로 둔다 */
@RestController
@RequestMapping("/api/bluearchive")
public class BlueArchiveController {

    /** 입력을 고칠 때마다 다시 계산하므로 넉넉히 둔다 (한 번 계산은 기록 100개여도 수십 ms) */
    private static final int LUCK_REQUESTS_PER_MINUTE = 60;

    private static final MediaType WEBP = MediaType.parseMediaType("image/webp");

    private final BlueArchiveCouponService coupons;
    private final MollulogFutureService futures;
    private final StudentImages studentImages;
    private final FixedWindowRateLimiter luckLimiter = new FixedWindowRateLimiter(LUCK_REQUESTS_PER_MINUTE);

    public BlueArchiveController(BlueArchiveCouponService coupons, MollulogFutureService futures, StudentImages studentImages) {
        this.coupons = coupons;
        this.futures = futures;
        this.studentImages = studentImages;
    }

    /** 지금 쓸 수 있는 쿠폰 (공식 공지에서 읽어 둔 목록) */
    @GetMapping("/codes")
    public RedeemCodes codes() {
        return coupons.codesForPage();
    }

    /** 미래시 (몰루로그에서 받아 둔 일정) */
    @GetMapping("/futures")
    public FutureSchedule futures() {
        return futures.scheduleForPage();
    }

    /** 함께 배포하는 아이콘에 아직 없는 미래시 새 학생의 그림. 없으면 404 (화면은 이름 첫 글자를 보여 준다) */
    @GetMapping("/students/{id}.webp")
    public ResponseEntity<byte[]> studentImage(@PathVariable String id) {
        return studentImages.image(id)
                .map(image -> ResponseEntity.ok().contentType(WEBP).cacheControl(CacheControl.maxAge(Duration.ofDays(7)).cachePublic()).body(image))
                .orElseGet(() -> ResponseEntity.notFound().cacheControl(CacheControl.maxAge(Duration.ofMinutes(10))).build());
    }

    /** 직접 입력한 모집 스택 기록의 운 */
    @PostMapping("/luck")
    public RecruitmentLuck.Result luck(@RequestBody RecruitmentLuckRequest request, HttpServletRequest servletRequest) {
        if (!luckLimiter.tryAcquire(servletRequest.getRemoteAddr())) {
            throw new UserFacingException(HttpStatus.TOO_MANY_REQUESTS, "계산 요청이 너무 많아요. 1분 뒤에 다시 시도해 주세요.");
        }
        return RecruitmentLuck.calculate(request);
    }
}
