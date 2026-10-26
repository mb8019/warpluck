package io.github.mb8019.warpluck.bluearchive;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

/**
 * 블루 아카이브 미래시. 몰루로그(mollulog.net)의 미래시 화면이 받는 데이터를 futuresRefresh 간격마다 다시 받는다.
 * 한국 서버 일정을 일본 서버 기준으로 미리 정리해 둔 곳이라, 한국 공지로 확정되지 않은 일정은 "예상"으로 표시한다.
 * 받지 못하면 예전에 받은 일정을 그대로 보여 주고, 그 사이 끝난 일정은 뺀다.
 */
@Component
public class MollulogFutureService {

    private static final Logger log = LoggerFactory.getLogger(MollulogFutureService.class);
    /** 이름·종류 같은 글자 값의 최대 길이 (그보다 길면 잘라서 보여 준다) */
    private static final int MAX_TEXT = 200;

    private final RestClient restClient;
    private final BlueArchiveProperties properties;
    private final Clock clock;
    private final ReentrantLock lock = new ReentrantLock();
    private List<FutureSchedule.Content> contents = List.of();
    private Instant checkedAt;
    private Instant failedAt;

    @Autowired
    public MollulogFutureService(RestClient blueArchiveRestClient, BlueArchiveProperties properties) {
        this(blueArchiveRestClient, properties, Clock.systemUTC());
    }

    MollulogFutureService(RestClient restClient, BlueArchiveProperties properties, Clock clock) {
        this.restClient = restClient;
        this.properties = properties;
        this.clock = clock;
    }

    public FutureSchedule schedule() {
        lock.lock();
        try {
            Instant now = clock.instant();
            boolean fresh = checkedAt != null && now.isBefore(checkedAt.plus(properties.futuresRefresh()));
            boolean waiting = failedAt != null && now.isBefore(failedAt.plus(properties.retryAfter()));
            if (properties.enabled() && !fresh && !waiting) {
                refresh(now);
            }
            // 몰루로그와 같은 기준: 끝나는 시각이 있으면 끝날 때까지, 없으면(상설 등) 시작할 때까지
            List<FutureSchedule.Content> live = contents.stream()
                    .filter(content -> now.isBefore(content.endAt() != null ? content.endAt() : content.startAt()))
                    .toList();
            return new FutureSchedule(live, checkedAt, checkedAt != null && failedAt != null);
        } finally {
            lock.unlock();
        }
    }

    private void refresh(Instant now) {
        try {
            // 응답이 charset 없는 text/x-script라서 글자로 받으면 ISO-8859-1로 읽힌다: 바이트로 받아 UTF-8로 푼다
            byte[] body = restClient.get().uri(properties.futuresUrl()).retrieve().body(byte[].class);
            if (body == null) {
                throw new IllegalArgumentException("empty body");
            }
            contents = parse(TurboStream.decode(new String(body, StandardCharsets.UTF_8)));
            checkedAt = now;
            failedAt = null;
            log.info("blue archive futures: {} contents", contents.size());
        } catch (RestClientException | JacksonException | IllegalArgumentException e) {
            log.info("mollulog futures unavailable: {}", e.getClass().getSimpleName());
            failedAt = now;
        }
    }

    /** 풀어 둔 데이터에서 일정만 꺼낸다. 미래시 데이터가 아니면 IllegalArgumentException */
    static List<FutureSchedule.Content> parse(JsonNode root) {
        JsonNode items = root.path("routes/futures").path("data").path("contents");
        if (!items.isArray()) {
            throw new IllegalArgumentException("no futures contents");
        }
        List<FutureSchedule.Content> out = new ArrayList<>();
        for (JsonNode item : items) {
            Instant startAt = instant(item.path("startAt"));
            String name = text(item.path("name"));
            if (startAt == null || name.isEmpty()) {
                continue;
            }
            List<String> tags = new ArrayList<>();
            item.path("tags").forEach(tag -> {
                if (tag.isString()) {
                    tags.add(text(tag));
                }
            });
            List<FutureSchedule.Recruitment> recruitments = new ArrayList<>();
            for (JsonNode recruitment : item.path("recruitments")) {
                String student = text(recruitment.path("studentName"));
                if (student.isEmpty()) {
                    continue;
                }
                recruitments.add(new FutureSchedule.Recruitment(
                        text(recruitment.path("recruitmentType")),
                        recruitment.path("pickup").asBoolean(false),
                        recruitment.path("rerun").asBoolean(false),
                        student,
                        studentId(recruitment.path("student").path("uid")),
                        instant(recruitment.path("since")),
                        instant(recruitment.path("until"))));
            }
            out.add(new FutureSchedule.Content(
                    text(item.path("uid")),
                    name,
                    text(item.path("contentType")),
                    item.path("raidInfo").path("raidType").isString() ? text(item.path("raidInfo").path("raidType")) : null,
                    text(item.path("runType")),
                    startAt,
                    instant(item.path("endAt")),
                    item.path("confirmed").asBoolean(false),
                    item.path("isSpoiler").asBoolean(false),
                    List.copyOf(tags),
                    List.copyOf(recruitments)));
        }
        out.sort(Comparator.comparing(FutureSchedule.Content::startAt));
        return List.copyOf(out);
    }

    private static String text(JsonNode node) {
        String text = node.isString() ? node.asString().strip() : "";
        return text.length() > MAX_TEXT ? text.substring(0, MAX_TEXT) : text;
    }

    /** 학생 번호는 숫자만 받는다 (아이콘 파일 이름으로 쓴다) */
    private static String studentId(JsonNode node) {
        String id = text(node);
        return id.matches("\\d{1,8}") ? id : null;
    }

    /** ISO 시각 글자나 (turbo-stream 날짜의) epoch 밀리초 */
    private static Instant instant(JsonNode node) {
        if (node.isNumber()) {
            return Instant.ofEpochMilli(node.asLong());
        }
        if (!node.isString()) {
            return null;
        }
        try {
            return Instant.parse(node.asString());
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
