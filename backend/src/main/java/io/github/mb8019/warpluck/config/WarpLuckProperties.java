package io.github.mb8019.warpluck.config;

import java.time.Duration;
import java.util.List;
import java.util.Set;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("warpluck")
public record WarpLuckProperties(
        Set<String> standardFiveStars,
        Hoyo hoyo,
        Ai ai) {

    /**
     * @param allowedHostSuffixes 워프 기록 URL로 허용할 호스트 (SSRF 방지용 화이트리스트)
     * @param pageDelay           페이지 요청 사이 대기 시간 (짧으면 retcode -110으로 차단됨)
     * @param maxPagesPerPool     배너 종류당 최대 페이지 수 (페이지당 20개)
     * @param requestsPerMinute   IP당 분당 기록 불러오기 횟수 (서버가 호요버스로 요청을 대신 보내므로 남용 방지)
     */
    public record Hoyo(
            List<String> allowedHostSuffixes,
            Duration pageDelay,
            Duration timeout,
            int maxPagesPerPool,
            int requestsPerMinute) {
    }

    /**
     * @param apiKey             비어 있으면 Claude 대신 템플릿 코멘트를 쓴다
     * @param refusalFallback    서버 측 거절 폴백 사용 여부 (Haiku 계열 모델은 미지원이라 false로)
     * @param requestsPerMinute  IP당 분당 AI 코멘트 생성 횟수 (캐시 적중은 세지 않음)
     */
    public record Ai(
            String apiKey,
            String model,
            long maxTokens,
            boolean refusalFallback,
            int requestsPerMinute) {

        public boolean enabled() {
            return apiKey != null && !apiKey.isBlank();
        }
    }
}
