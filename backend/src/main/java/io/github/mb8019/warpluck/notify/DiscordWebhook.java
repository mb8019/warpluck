package io.github.mb8019.warpluck.notify;

import java.net.URI;
import java.time.Duration;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import tools.jackson.databind.json.JsonMapper;

/**
 * 디스코드 웹후크로 메시지 하나를 보낸다 (리딤코드 알림과 유튜브 영상 알림이 같이 쓴다).
 * 웹후크 주소는 비밀값이라 로그에 남기지 않는다 (오류도 상태 코드만 남긴다).
 */
final class DiscordWebhook {

    private static final Logger log = LoggerFactory.getLogger(DiscordWebhook.class);

    private final RestClient restClient;
    private final String url;

    DiscordWebhook(RestClient restClient, String url) {
        this.restClient = restClient;
        this.url = url;
    }

    /** 디스코드가 받았으면 true. 거절·리다이렉트·연결 실패는 false (보낸 것으로 치지 않는다) */
    boolean post(Map<String, Object> payload) {
        try {
            // 길이를 정해서 한 번에 보낸다: 객체를 그대로 넘기면 JDK HTTP 클라이언트가 길이 없이(chunked) 보내서
            // 받는 쪽에 따라 빈 본문으로 읽힌다
            byte[] json = JsonMapper.shared().writeValueAsBytes(payload);
            HttpStatusCode status = restClient.post()
                    .uri(URI.create(url.strip()))
                    .contentType(MediaType.APPLICATION_JSON)
                    .contentLength(json.length)
                    .body(json)
                    .retrieve()
                    .toBodilessEntity()
                    .getStatusCode();
            // 리다이렉트(3xx)는 따라가지 않으므로 디스코드가 글을 받지 못한 것이다: 보낸 것으로 치지 않는다
            if (!status.is2xxSuccessful()) {
                log.warn("discord webhook refused the notification: {}", status.value());
                return false;
            }
            return true;
        } catch (RestClientResponseException e) {
            log.warn("discord webhook refused the notification: {}", e.getStatusCode().value());
        } catch (RestClientException | IllegalArgumentException e) {
            log.warn("discord webhook unavailable: {}", e.getClass().getSimpleName());
        }
        return false;
    }

    /** 메시지 사이를 띄운다 (디스코드 속도 제한). 서버가 꺼지는 중이라 멈추라는 신호를 받으면 false (남은 것은 다음에 보낸다) */
    static boolean pause(Duration pause) {
        if (pause.isZero()) {
            return true;
        }
        try {
            Thread.sleep(pause);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
