package io.github.mb8019.warpluck.maplestory;

import java.net.URI;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Semaphore;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;
import io.github.mb8019.warpluck.config.UserFacingException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 스타포스 운 분석에 쓰는 강화 기록을 방문자의 넥슨 Open API 키로 받는다.
 * 키는 이 요청 동안 넥슨에 보내는 헤더로만 쓴다: 저장하지 않고, 로그·오류 글·응답에 넣지 않는다 (받은 기록도 남기지 않는다).
 * 넥슨은 하루 치씩만 주므로(date) 날마다 요청 하나, 많으면 next_cursor로 이어 받는다. 개발 단계 키는 1초에 5번까지라 요청 사이를 띄운다
 */
@Service
public class StarforceHistoryService {

    private static final Logger log = LoggerFactory.getLogger(StarforceHistoryService.class);
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final String KEY_HEADER = "x-nxopen-api-key";
    private static final String PATH = "/maplestory/v1/history/starforce";
    private static final Pattern KEY = Pattern.compile("[A-Za-z0-9_\\-]{10,300}");
    private static final Pattern ERROR_NAME = Pattern.compile("OPENAPI\\d{5}");
    /** 한 번에 받는 날 수 (요청 하나가 오래 걸리지 않게. 화면이 나눠서 여러 번 부른다) */
    public static final int MAX_DAYS = 16;
    /** 2025년 3월 20일 개편(하락 없음, 30성) 다음 날부터. 그 전 기록은 규칙이 달라 견주지 않는다 */
    public static final LocalDate FIRST_DAY = LocalDate.of(2025, 3, 21);
    /** 한 번에 달라는 수 (넥슨의 최대) */
    static final int PAGE_SIZE = 1000;
    /** 하루에 이어 받는 쪽 수 (하루 10,000번 넘는 강화는 다 받지 않는다) */
    static final int PAGES_PER_DAY = 10;
    /** 한 번의 응답에 담는 시도 수의 한도 */
    static final int MAX_ATTEMPTS = 50_000;
    /** 한 번의 요청에 쓰는 시간의 한도 (16일이면 보통 5~10초) */
    private static final java.time.Duration DEADLINE = java.time.Duration.ofSeconds(45);
    /** 요청 사이 (1초 5번 한도 아래로) */
    static final long GAP_MILLIS = 230;
    /** 넥슨이 "너무 많이 불렀다"고 하면 이만큼 쉬고 한 번만 다시 해 본다 */
    static final long RETRY_MILLIS = 1200;
    /** 동시에 받는 요청 수 (요청마다 스레드 하나를 몇 초 쓴다) */
    private static final int AT_ONCE = 6;

    /** 쉬는 방법 (테스트에서는 쉬지 않는다) */
    interface Pause {
        void millis(long millis) throws InterruptedException;
    }

    private final RestClient restClient;
    private final MapleProperties properties;
    private final Clock clock;
    private final Pause pause;
    private final Semaphore running = new Semaphore(AT_ONCE);

    @Autowired
    public StarforceHistoryService(RestClient nexonRestClient, MapleProperties properties) {
        this(nexonRestClient, properties, Clock.systemUTC(), Thread::sleep);
    }

    StarforceHistoryService(RestClient restClient, MapleProperties properties, Clock clock, Pause pause) {
        this.restClient = restClient;
        this.properties = properties;
        this.clock = clock;
        this.pause = pause;
    }

    /** 넥슨 키의 모양인지 (헤더에 넣어도 되는 글자만) */
    public static boolean keyShaped(String key) {
        return key != null && KEY.matcher(key).matches();
    }

    /** 지금 받는 요청이 가득 찼는지 (가득이면 받으러 가기 전에 거절한다) */
    public boolean busy() {
        return running.availablePermits() == 0;
    }

    /** 오늘 (한국 날짜) */
    public LocalDate today() {
        return clock.instant().atZone(KST).toLocalDate();
    }

    /** from부터 to까지(둘 다 포함)의 강화 기록 */
    public StarforceHistory history(String key, LocalDate from, LocalDate to) {
        if (!properties.usable()) {
            throw new UserFacingException(HttpStatus.SERVICE_UNAVAILABLE, "지금은 스타포스 기록을 받을 수 없어요.");
        }
        if (!running.tryAcquire()) {
            throw new UserFacingException(HttpStatus.SERVICE_UNAVAILABLE, "지금 기록을 받는 사람이 많아요. 잠시 뒤에 다시 해 주세요.");
        }
        try {
            List<StarforceHistory.Attempt> attempts = new ArrayList<>();
            boolean truncated = false;
            int unread = 0;
            boolean first = true;
            long deadline = System.nanoTime() + DEADLINE.toNanos();
            for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
                String cursor = null;
                Set<String> seen = new HashSet<>();
                for (int page = 0; ; page++) {
                    // 방문자가 그만 받기를 눌렀거나 떠났어도 서버는 모른다: 너무 오래 걸리면 그만둔다 (방문자의 넥슨 한도를 더 쓰지 않게)
                    if (System.nanoTime() > deadline) {
                        throw new UserFacingException(HttpStatus.GATEWAY_TIMEOUT, "넥슨에서 기록을 받는 데 너무 오래 걸려서 멈췄어요. 잠시 뒤에 다시 해 주세요.");
                    }
                    if (!first) {
                        pause.millis(GAP_MILLIS);
                    }
                    first = false;
                    NexonStarforce.Page got = get(key, day, cursor);
                    int room = MAX_ATTEMPTS - attempts.size();
                    attempts.addAll(got.attempts().size() > room ? got.attempts().subList(0, room) : got.attempts());
                    unread += got.unread();
                    cursor = got.nextCursor();
                    if (cursor == null) {
                        break;
                    }
                    // 같은 쪽을 또 주려 하거나(받지 않는다) 너무 많으면 그만 받는다
                    if (!seen.add(cursor) || page + 1 >= PAGES_PER_DAY || attempts.size() >= MAX_ATTEMPTS) {
                        truncated = true;
                        break;
                    }
                }
                if (attempts.size() >= MAX_ATTEMPTS && day.isBefore(to)) {
                    truncated = true;
                    break;
                }
            }
            return new StarforceHistory(from.toString(), to.toString(), List.copyOf(attempts), truncated, unread);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new UserFacingException(HttpStatus.SERVICE_UNAVAILABLE, "기록을 받다가 멈췄어요. 다시 해 주세요.");
        } finally {
            running.release();
        }
    }

    private NexonStarforce.Page get(String key, LocalDate day, String cursor) throws InterruptedException {
        // cursor를 주면 date 없이 묻는다 (설명서: 둘 중 하나)
        // 값은 틀에 끼워 넣는다: 그래야 cursor의 +, /, =까지 %로 바뀐다 (그냥 붙이면 +가 그대로 가서 받는 쪽이 빈칸으로 읽는다)
        URI uri = UriComponentsBuilder.fromUriString(properties.apiUrl() + PATH).queryParam("count", PAGE_SIZE)
                .queryParam(cursor == null ? "date" : "cursor", "{value}").encode().buildAndExpand(cursor == null ? day.toString() : cursor).toUri();
        for (int attempt = 0; ; attempt++) {
            try {
                byte[] body = restClient.get().uri(uri).header(KEY_HEADER, key).retrieve().body(byte[].class);
                if (body == null) {
                    throw unreadable();
                }
                return NexonStarforce.page(JsonMapper.shared().readTree(body), day);
            } catch (RestClientResponseException e) {
                int status = e.getStatusCode().value();
                if (status == 429 && attempt == 0) {
                    pause.millis(RETRY_MILLIS);
                    continue;
                }
                throw refused(status, errorName(e.getResponseBodyAsByteArray()));
            } catch (RestClientException | JacksonException | IllegalArgumentException e) {
                // 연결 실패, 모양이 다른 응답: 까닭의 글은 남기지 않는다 (주소·헤더가 섞여 있을 수 있다)
                log.info("starforce history: not received ({})", e.getClass().getSimpleName());
                throw unreadable();
            }
        }
    }

    private static UserFacingException unreadable() {
        return new UserFacingException(HttpStatus.BAD_GATEWAY, "넥슨에서 기록을 받지 못했어요. 잠시 뒤에 다시 해 주세요.");
    }

    /** 넥슨이 거절한 까닭을 안내로 바꾼다 (설명서의 오류 이름: 00005 키가 틀림, 00007 호출량 초과, 00009 자료 준비 중, 00010 게임 점검, 00011 API 점검) */
    private static UserFacingException refused(int status, String name) {
        log.info("starforce history: nexon answered {} {}", status, name);
        if ("OPENAPI00005".equals(name)) {
            return new UserFacingException(HttpStatus.BAD_REQUEST, "넥슨이 이 API 키를 받아 주지 않았어요. 키를 다시 확인해 주세요.");
        }
        if (status == 429 || "OPENAPI00007".equals(name)) {
            return new UserFacingException(HttpStatus.TOO_MANY_REQUESTS, "넥슨의 요청 한도에 걸렸어요. 잠시 뒤에 다시 해 주세요. 하루 한도를 다 썼으면 내일 다시 받을 수 있어요.");
        }
        if ("OPENAPI00010".equals(name) || "OPENAPI00011".equals(name)) {
            return new UserFacingException(HttpStatus.BAD_GATEWAY, "넥슨이 점검 중이라 기록을 받지 못했어요. 점검이 끝난 뒤에 다시 해 주세요.");
        }
        if ("OPENAPI00009".equals(name)) {
            return new UserFacingException(HttpStatus.BAD_GATEWAY, "넥슨이 기록을 준비하는 중이에요. 조금 뒤에 다시 해 주세요.");
        }
        if (status == 403 || "OPENAPI00002".equals(name)) {
            return new UserFacingException(HttpStatus.BAD_REQUEST, "이 API 키로는 스타포스 기록을 받을 수 없어요. 메이플스토리용으로 만든 키인지 확인해 주세요.");
        }
        return unreadable();
    }

    /** 오류 응답의 이름 (OPENAPI00005 꼴일 때만. 그 밖의 글은 읽지 않는다) */
    private static String errorName(byte[] body) {
        try {
            JsonNode name = JsonMapper.shared().readTree(body).path("error").path("name");
            return name.isString() && ERROR_NAME.matcher(name.asString()).matches() ? name.asString() : "-";
        } catch (JacksonException | IllegalArgumentException e) {
            return "-";
        }
    }
}
