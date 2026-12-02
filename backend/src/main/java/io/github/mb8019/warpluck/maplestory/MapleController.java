package io.github.mb8019.warpluck.maplestory;

import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import io.github.mb8019.warpluck.config.FixedWindowRateLimiter;
import io.github.mb8019.warpluck.config.UserFacingException;

/**
 * 메이플스토리 소식 (받아 둔 것만 돌려주므로 요청이 많아도 넥슨에 묻지 않는다)과
 * 스타포스 강화 기록 (방문자의 넥슨 키로 그때 받는다. 키와 기록은 남기지 않는다)
 */
@RestController
@RequestMapping("/api/maplestory")
public class MapleController {

    /** IP마다 10분에 받을 수 있는 날 수 (받을 수 있는 기간 전부를 두 번 받을 만큼: 받다가 실패하면 다시 받을 수 있게) */
    static final int DAYS_PER_WINDOW = 1500;

    private final MapleNewsService service;
    private final StarforceHistoryService starforce;
    private final MapleProperties properties;
    private final FixedWindowRateLimiter limiter = new FixedWindowRateLimiter(DAYS_PER_WINDOW, Duration.ofMinutes(10));

    public MapleController(MapleNewsService service, StarforceHistoryService starforce, MapleProperties properties) {
        this.service = service;
        this.starforce = starforce;
        this.properties = properties;
    }

    /**
     * 스타포스 강화 기록을 받는 요청. 날짜는 한국 날짜(YYYY-MM-DD), 둘 다 포함.
     * 키가 로그에 찍히지 않게 toString을 따로 둔다 (레코드의 기본 toString은 모든 값을 적는다)
     */
    public record StarforceRequest(String key, String from, String to) {
        @Override
        public String toString() {
            return "StarforceRequest[key=(가림), from=" + from + ", to=" + to + "]";
        }
    }

    /** 방문자의 넥슨 키로 강화 기록을 받는다 (한 번에 MAX_DAYS일까지. 화면이 기간을 나눠 여러 번 부른다) */
    @PostMapping("/starforce/history")
    public ResponseEntity<StarforceHistory> starforceHistory(@RequestBody StarforceRequest body, HttpServletRequest request) {
        if (!properties.usable()) {
            throw new UserFacingException(HttpStatus.SERVICE_UNAVAILABLE, "지금은 스타포스 기록을 받을 수 없어요.");
        }
        String key = body.key() == null ? "" : body.key().strip();
        if (!StarforceHistoryService.keyShaped(key)) {
            throw new UserFacingException(HttpStatus.BAD_REQUEST, "넥슨 API 키의 모양이 아니에요. 키를 그대로 붙여 넣어 주세요.");
        }
        LocalDate from = day(body.from());
        LocalDate to = day(body.to());
        LocalDate today = starforce.today();
        // 방문자의 시계가 조금 빨라 내일로 넘어가 있을 수 있다: 내일까지는 받아 주고 오늘까지만 묻는다
        if (from == null || to == null || to.isBefore(from) || from.isBefore(StarforceHistoryService.FIRST_DAY) || to.isAfter(today.plusDays(1))) {
            throw new UserFacingException(HttpStatus.BAD_REQUEST,
                    "받을 기간이 올바르지 않아요. " + StarforceHistoryService.FIRST_DAY + "부터 오늘까지의 날짜로 정해 주세요.");
        }
        if (ChronoUnit.DAYS.between(from, to) + 1 > StarforceHistoryService.MAX_DAYS) {
            throw new UserFacingException(HttpStatus.BAD_REQUEST, "한 번에 " + StarforceHistoryService.MAX_DAYS + "일까지 받을 수 있어요.");
        }
        if (from.isAfter(today)) {
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new StarforceHistory(from.toString(), to.toString(), java.util.List.of(), false, 0));
        }
        if (to.isAfter(today)) {
            to = today;
        }
        // 받을 자리가 없으면 한도를 쓰기 전에 거절한다
        if (starforce.busy()) {
            throw new UserFacingException(HttpStatus.SERVICE_UNAVAILABLE, "지금 기록을 받는 사람이 많아요. 잠시 뒤에 다시 해 주세요.");
        }
        int days = (int) ChronoUnit.DAYS.between(from, to) + 1;
        if (!limiter.tryAcquire(request.getRemoteAddr(), days)) {
            throw new UserFacingException(HttpStatus.TOO_MANY_REQUESTS, "기록 요청이 너무 많아요. 10분 뒤에 다시 시도해 주세요.");
        }
        // 방문자의 기록이라 어디에도 저장되지 않게 한다
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(starforce.history(key, from, to));
    }

    private static LocalDate day(String text) {
        if (text == null || !text.matches("\\d{4}-\\d{2}-\\d{2}")) {
            return null;
        }
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    @GetMapping("/news")
    public MapleNews news() {
        if (!properties.enabled()) {
            throw new UserFacingException(HttpStatus.SERVICE_UNAVAILABLE, "지금은 메이플스토리 소식을 볼 수 없어요.");
        }
        return service.news();
    }
}
