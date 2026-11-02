package io.github.mb8019.warpluck.bluearchive;

import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * 미래시 학생 그림 중, 함께 배포하는 아이콘(SchaleDB로 만든 것)에 아직 없는 새 학생의 그림.
 * 몰루로그가 미래시에 쓰는 학생 그림을 서버가 한 번 받아 두었다가 돌려준다. 그래서 새 학생이 미래시에 올라오면 그림도 바로 보인다.
 *
 * <p>사용자 브라우저가 바깥 사이트에 직접 가지 않게 서버가 대신 받는다. 지금 미래시에 나오는 학생 번호만 받아서, 아무 그림이나 대신 받아 주지 않는다.
 * 받지 못하면 retryAfter 동안 다시 묻지 않는다 (그동안 화면은 이름 첫 글자를 보여 준다).
 */
@Component
public class StudentImages {

    /** 학생 그림 하나의 최대 크기 (실제로는 수십 KB) */
    static final int MAX_BYTES = 512 * 1024;
    /** 기억해 두는 그림 수 (미래시에 나오는 학생은 많아야 수십 명) */
    static final int MAX_CACHED = 200;
    private static final Pattern ID = Pattern.compile("\\d{4,6}");

    private final RestClient restClient;
    private final MollulogFutureService futures;
    private final BlueArchiveProperties properties;
    private final Clock clock;
    private final Map<String, byte[]> images = new ConcurrentHashMap<>();
    private final Map<String, Instant> failedAt = new ConcurrentHashMap<>();

    @Autowired
    public StudentImages(RestClient blueArchiveRestClient, MollulogFutureService futures, BlueArchiveProperties properties) {
        this(blueArchiveRestClient, futures, properties, Clock.systemUTC());
    }

    StudentImages(RestClient restClient, MollulogFutureService futures, BlueArchiveProperties properties, Clock clock) {
        this.restClient = restClient;
        this.futures = futures;
        this.properties = properties;
        this.clock = clock;
    }

    /** 학생 그림 (webp). 미래시에 없는 번호이거나 받지 못하면 비어 있다 */
    public Optional<byte[]> image(String id) {
        if (!properties.enabled() || id == null || !ID.matcher(id).matches() || base() == null) {
            return Optional.empty();
        }
        byte[] known = images.get(id);
        if (known != null) {
            return Optional.of(known);
        }
        if (!inFutures(id)) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        Instant failed = failedAt.get(id);
        if (failed != null && now.isBefore(failed.plus(properties.retryAfter()))) {
            return Optional.empty();
        }
        byte[] body = fetch(id);
        if (body == null) {
            failedAt.put(id, now);
            return Optional.empty();
        }
        failedAt.remove(id);
        if (images.size() < MAX_CACHED) {
            images.put(id, body);
        }
        return Optional.of(body);
    }

    private boolean inFutures(String id) {
        return futures.scheduleForPage().contents().stream()
                .flatMap(content -> content.recruitments().stream())
                .anyMatch(recruitment -> id.equals(recruitment.studentId()));
    }

    /** 받은 글이 webp 그림이고 너무 크지 않을 때만 돌려준다 */
    private byte[] fetch(String id) {
        try {
            byte[] body = restClient.get().uri(URI.create(base() + id + ".webp")).exchange((request, response) -> {
                if (!response.getStatusCode().is2xxSuccessful()) {
                    return null;
                }
                try (InputStream in = response.getBody()) {
                    return in.readNBytes(MAX_BYTES + 1);
                }
            });
            return isWebp(body) ? body : null;
        } catch (RestClientException | IllegalArgumentException e) {
            return null;
        }
    }

    /** RIFF....WEBP 로 시작하는 webp 파일인지 (크기 제한 포함) */
    static boolean isWebp(byte[] body) {
        return body != null && body.length > 12 && body.length <= MAX_BYTES
                && Arrays.equals(body, 0, 4, "RIFF".getBytes(StandardCharsets.US_ASCII), 0, 4)
                && Arrays.equals(body, 8, 12, "WEBP".getBytes(StandardCharsets.US_ASCII), 0, 4);
    }

    /** 그림 주소 앞부분 (https만, 끝에 /). 설정이 이상하면 null */
    private String base() {
        String url = properties.studentImageUrl() == null ? "" : properties.studentImageUrl().strip();
        if (!url.matches("https?://[^\\s?#]+")) {
            return null;
        }
        return url.endsWith("/") ? url : url + "/";
    }
}
