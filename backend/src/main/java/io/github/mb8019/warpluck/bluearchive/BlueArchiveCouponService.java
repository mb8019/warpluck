package io.github.mb8019.warpluck.bluearchive;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.locks.ReentrantLock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import io.github.mb8019.warpluck.codes.RedeemCodes;
import io.github.mb8019.warpluck.config.BackgroundRefresh;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 블루 아카이브 한국 서버 쿠폰. 공식 커뮤니티의 진행 이벤트·공지사항 첫 페이지에서 최근 공지를 골라 본문의 쿠폰 번호를 읽는다.
 *
 * <p>목록은 refresh 간격마다 다시 확인하고, 공지 본문은 처음 보는 공지만 받는다 (이미 읽은 공지는 기억해 둔다).
 * 사용 기한이 지난 쿠폰은 다시 확인하기 전이라도 뺀다. 받지 못하면 예전에 읽은 목록을 그대로 보여 준다.
 * 화면(codesForPage)은 읽어 둔 목록을 바로 주고 오래됐으면 뒤에서 다시 확인한다. 디스코드 알림(codes)은 확인이 끝날 때까지 기다린다.
 */
@Component
public class BlueArchiveCouponService {

    static final String SLUG = "bluearchive";
    /** 쿠폰 등록 페이지 (iOS·PC는 여기서 회원 코드와 함께 입력한다. 안드로이드·스팀은 게임 안에서) */
    static final String REDEEM_URL = "https://mcoupon.nexon.com/bluearchive";
    /** 공지 본문을 동시에 받는 수 */
    private static final int READERS = 4;
    private static final Logger log = LoggerFactory.getLogger(BlueArchiveCouponService.class);

    private final RestClient restClient;
    private final BlueArchiveProperties properties;
    private final Clock clock;
    private final ReentrantLock lock = new ReentrantLock();
    /** 읽은 공지 (threadId → 찾은 쿠폰). 목록에서 빠진 공지는 지운다 */
    private final Map<String, Notice> notices = new HashMap<>();
    /** 화면은 락 없이 읽는다 (확인하는 동안 기다리지 않게) */
    private volatile List<RedeemCodes.Code> codes = List.of();
    private volatile Instant checkedAt;
    private volatile Instant failedAt;
    private final BackgroundRefresh refresher;

    @Autowired
    public BlueArchiveCouponService(RestClient blueArchiveRestClient, BlueArchiveProperties properties) {
        this(blueArchiveRestClient, properties, Clock.systemUTC());
    }

    BlueArchiveCouponService(RestClient restClient, BlueArchiveProperties properties, Clock clock) {
        this(restClient, properties, clock, null);
    }

    /** background: 뒤에서 다시 확인할 때 쓰는 실행기 (null이면 가상 스레드) */
    BlueArchiveCouponService(RestClient restClient, BlueArchiveProperties properties, Clock clock, Executor background) {
        this.restClient = restClient;
        this.properties = properties;
        this.clock = clock;
        this.refresher = background == null ? new BackgroundRefresh() : new BackgroundRefresh(background);
    }

    /** 공지 한 편: 올린 시각, 주소, 그 안의 쿠폰 */
    private record Notice(Instant postedAt, String url, List<NexonCouponParser.Coupon> coupons) {
    }

    /** 게시판 목록의 공지 한 줄 */
    private record Listed(String threadId, String boardId, Instant postedAt) {
    }

    /** 서버가 켜지면 뒤에서 미리 읽어 둔다 (켜진 뒤 첫 방문자가 공지 수십 개를 읽는 몇 초를 기다리지 않게) */
    @EventListener(ApplicationReadyEvent.class)
    void warmUp() {
        if (properties.enabled()) {
            refresher.start(this::codes);
        }
    }

    /** 다시 확인할 때가 됐는지. 지난번에 일부 공지를 못 읽었으면 refresh까지 기다리지 않고 retryAfter 뒤에 그 공지만 다시 읽는다 */
    private boolean due(Instant now) {
        return due(now, properties.refresh());
    }

    private boolean due(Instant now, Duration maxAge) {
        boolean fresh = checkedAt != null && failedAt == null && now.isBefore(checkedAt.plus(maxAge));
        boolean waiting = failedAt != null && now.isBefore(failedAt.plus(properties.retryAfter()));
        return properties.enabled() && !fresh && !waiting;
    }

    /** 오래됐으면(refresh 간격이 지났으면) 다시 확인이 끝날 때까지 기다린다 */
    public RedeemCodes codes() {
        return codes(properties.refresh());
    }

    /**
     * 확인한 지 maxAge가 지났으면 다시 확인이 끝날 때까지 기다린다. 디스코드 알림은 짧게 줘서 확인하는 때마다 새로 읽는다
     * (화면이 조금 전에 읽어 둔 목록 때문에 그 사이 올라온 쿠폰 공지를 한 시간 늦게 알리지 않게)
     */
    public RedeemCodes codes(Duration maxAge) {
        lock.lock();
        try {
            Instant now = clock.instant();
            if (due(now, maxAge)) {
                refresh(now);
            }
            return snapshot(now);
        } finally {
            lock.unlock();
        }
    }

    /** 화면용: 읽어 둔 목록을 바로 주고, 오래됐으면 뒤에서 다시 확인한다. 아직 한 번도 확인하지 않았으면 기다린다 */
    public RedeemCodes codesForPage() {
        if (checkedAt == null && failedAt == null) {
            return codes();
        }
        if (due(clock.instant())) {
            refresher.start(this::codes);
        }
        return snapshot(clock.instant());
    }

    private RedeemCodes snapshot(Instant now) {
        Instant checked = checkedAt;
        boolean stale = checked != null && failedAt != null;
        List<RedeemCodes.Code> live = codes.stream()
                .filter(code -> code.expiresAt() == null || now.isBefore(code.expiresAt()))
                .toList();
        return new RedeemCodes(SLUG, true, live, checked, stale);
    }

    private void refresh(Instant now) {
        List<Listed> listed = new ArrayList<>();
        boolean complete = true;
        for (String board : properties.couponBoards()) {
            List<Listed> threads = list(board, now);
            if (threads == null) {
                complete = false;
            } else {
                listed.addAll(threads);
            }
        }
        Map<String, Notice> read = readAll(listed.stream().filter(thread -> !notices.containsKey(thread.threadId())).toList());
        for (Listed thread : listed) {
            if (!notices.containsKey(thread.threadId())) {
                Notice notice = read.get(thread.threadId());
                if (notice == null) {
                    complete = false;
                } else {
                    notices.put(thread.threadId(), notice);
                }
            }
        }
        if (!complete && listed.isEmpty()) {
            failedAt = now;
            return;
        }
        // 목록 하나라도 받았으면 그걸로 갱신한다. 못 받은 게시판의 공지는 지우지 않고 그대로 쓴다
        if (complete) {
            notices.keySet().retainAll(listed.stream().map(Listed::threadId).toList());
        }
        codes = collect(now);
        checkedAt = now;
        failedAt = complete ? null : now;
        log.info("blue archive coupons: {} from {} notices", codes.size(), notices.size());
    }

    /**
     * 같은 쿠폰이 새 쿠폰 안내와 유효 기간 안내에 함께 나오면 하나로 합친다: 보상·기한은 아는 쪽을 쓰고,
     * 주소는 먼저 올라온 공지(처음 알린 공지)를 쓴다. 처음 알린 공지가 최근인 쿠폰이 위로 온다
     */
    private List<RedeemCodes.Code> collect(Instant now) {
        List<Notice> ordered = notices.values().stream().sorted(Comparator.comparing(Notice::postedAt)).toList();
        Map<String, RedeemCodes.Code> merged = new LinkedHashMap<>();
        Map<String, Instant> firstSeen = new HashMap<>();
        for (Notice notice : ordered) {
            for (NexonCouponParser.Coupon coupon : notice.coupons()) {
                firstSeen.putIfAbsent(coupon.code(), notice.postedAt());
                merged.merge(coupon.code(),
                        new RedeemCodes.Code(coupon.code(), coupon.rewards(), REDEEM_URL, coupon.expiresAt(), notice.url()),
                        (before, after) -> new RedeemCodes.Code(before.code(),
                                before.rewards().isEmpty() ? after.rewards() : before.rewards(), REDEEM_URL,
                                after.expiresAt() != null ? after.expiresAt() : before.expiresAt(), before.noticeUrl()));
            }
        }
        return merged.values().stream()
                // 기한을 못 찾은 쿠폰은 공지 뒤 undatedLifetime 동안만 보여 준다
                .filter(code -> code.expiresAt() != null
                        || now.isBefore(firstSeen.get(code.code()).plus(properties.undatedLifetime())))
                .sorted(Comparator.comparing((RedeemCodes.Code code) -> firstSeen.get(code.code())).reversed())
                .toList();
    }

    /** 게시판 첫 페이지에서 lookback 안에 올라온 공지. 받지 못하면 null */
    private List<Listed> list(String board, Instant now) {
        JsonNode body = get(properties.forumUrl() + "/api/v1/board/" + board
                + "/threads?alias=bluearchive&pageNo=1&paginationType=PAGING&pageSize=15&blockSize=5&hideType=WEB");
        if (body == null || !body.path("threads").isArray()) {
            return null;
        }
        Instant since = now.minus(properties.couponLookback());
        List<Listed> out = new ArrayList<>();
        for (JsonNode thread : body.path("threads")) {
            String id = thread.path("threadId").asString("");
            long created = thread.path("createDate").asLong(0);
            if (!id.matches("\\d{1,12}") || created <= 0 || thread.path("isDelete").asBoolean(false)) {
                continue;
            }
            Instant postedAt = Instant.ofEpochSecond(created);
            if (postedAt.isAfter(since)) {
                out.add(new Listed(id, board, postedAt));
            }
        }
        return out;
    }

    /**
     * 처음 보는 공지 본문을 READERS개씩 동시에 받는다 (처음 열 때 공지 수십 개를 하나씩 받으면 10초 가까이 걸린다).
     * 받지 못한 공지는 결과에 없다
     */
    private Map<String, Notice> readAll(List<Listed> threads) {
        Map<String, Notice> out = new ConcurrentHashMap<>();
        Semaphore slots = new Semaphore(READERS);
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (Listed thread : threads) {
                executor.submit(() -> {
                    slots.acquireUninterruptibly();
                    try {
                        Notice notice = read(thread);
                        if (notice != null) {
                            out.put(thread.threadId(), notice);
                        }
                    } finally {
                        slots.release();
                    }
                });
            }
        }
        return out;
    }

    private Notice read(Listed thread) {
        JsonNode body = get(properties.forumUrl() + "/api/v1/thread/" + thread.threadId() + "?alias=bluearchive");
        if (body == null || !body.path("content").isString()) {
            return null;
        }
        List<NexonCouponParser.Coupon> coupons = NexonCouponParser.parse(body.path("title").asString(""),
                body.path("content").asString(""), thread.postedAt());
        String url = properties.forumUrl() + "/bluearchive/board_view?board=" + thread.boardId() + "&thread=" + thread.threadId();
        return new Notice(thread.postedAt(), url, coupons);
    }

    private JsonNode get(String url) {
        try {
            // JSON은 UTF-8이다 (서버가 charset을 빼고 보내도 글자가 깨지지 않게 바이트로 받는다)
            byte[] body = restClient.get().uri(url).retrieve().body(byte[].class);
            return body == null ? null : JsonMapper.shared().readTree(body);
        } catch (RestClientException | JacksonException e) {
            log.info("blue archive forum unavailable: {}", e.getClass().getSimpleName());
            return null;
        }
    }
}
