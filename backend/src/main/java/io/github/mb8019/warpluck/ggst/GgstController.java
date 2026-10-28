package io.github.mb8019.warpluck.ggst;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.github.mb8019.warpluck.config.FixedWindowRateLimiter;
import io.github.mb8019.warpluck.config.UserFacingException;

/** 길티기어 -Strive- 닉네임 검색과 전적 (puddle.farm 자료) */
@RestController
@RequestMapping("/api/ggst")
public class GgstController {

    /** 검색어 최대 길이 (게임 닉네임보다 넉넉하게) */
    static final int MAX_QUERY = 40;
    private static final int REQUESTS_PER_MINUTE = 30;

    private final GgstService service;
    private final FixedWindowRateLimiter limiter = new FixedWindowRateLimiter(REQUESTS_PER_MINUTE);

    public GgstController(GgstService service) {
        this.service = service;
    }

    @GetMapping("/search")
    public GgstSearch search(@RequestParam("name") String name, HttpServletRequest request) {
        String query = name.strip();
        if (query.isEmpty() || query.length() > MAX_QUERY || query.chars().anyMatch(Character::isISOControl)) {
            throw new UserFacingException(HttpStatus.BAD_REQUEST, "닉네임을 1~" + MAX_QUERY + "자로 입력해 주세요.");
        }
        limit(request);
        return service.search(query);
    }

    @GetMapping("/players/{id}")
    public GgstProfile player(@PathVariable("id") String id, HttpServletRequest request) {
        if (!id.matches("\\d{1,19}") || !fitsLong(id)) {
            throw new UserFacingException(HttpStatus.BAD_REQUEST, "플레이어 번호가 올바르지 않아요.");
        }
        limit(request);
        return service.profile(id);
    }

    /** puddle.farm의 플레이어 번호는 64비트 정수다 (그보다 크면 puddle.farm이 거절해서 "받지 못했어요"로 보이므로 미리 막는다) */
    private static boolean fitsLong(String id) {
        try {
            Long.parseLong(id);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private void limit(HttpServletRequest request) {
        if (!limiter.tryAcquire(request.getRemoteAddr())) {
            throw new UserFacingException(HttpStatus.TOO_MANY_REQUESTS, "전적 요청이 너무 많아요. 1분 뒤에 다시 시도해 주세요.");
        }
    }
}
