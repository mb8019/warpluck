package io.github.mb8019.warpluck.config;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;

import io.github.mb8019.warpluck.game.ItemKind;

/**
 * @param standardPools 게임 slug별 상시 최고 등급 아이템. 이벤트 배너에서 이게 나오면 픽뚫이다.
 */
@ConfigurationProperties("warpluck")
public record WarpLuckProperties(
        Map<String, List<StandardItem>> standardPools,
        Hoyo hoyo,
        Kuro kuro,
        Ai ai,
        Enka enka) {

    /**
     * 명조 튜닝 기록 API. 기록 링크의 호스트가 아니라 이 주소로만 요청한다 (링크 값은 요청 본문에만 쓴다).
     *
     * @param globalApi 글로벌 서버 (테스트에서 가짜 서버로 바꿀 수 있게 설정으로 둔다)
     * @param chinaApi  중국 서버
     */
    public record Kuro(String globalApi, String chinaApi) {
    }

    /**
     * UID 공개 프로필(닉네임·레벨) 조회. 뽑기 기록은 주지 않는다.
     *
     * @param baseUrl 테스트에서 바꿀 수 있게 설정으로 둔다
     */
    public record Enka(boolean enabled, String baseUrl, Duration timeout) {
    }

    /**
     * @param id        기록의 item_id (원신 기록 API는 item_id를 비워서 줘서 이름으로도 찾는다)
     * @param names     한국어·영어 이름
     * @param since     이 날짜부터 상시 (그 전에는 자기 픽업 배너가 있던 한정이라 나와도 픽뚫이 아님). 없으면 처음부터 상시
     * @param ambiguous 픽뚫로도, 자기 복각 픽업으로도 나올 수 있는 아이템 (스타레일 「별빛 인연의 초대」 후보)
     * @param ambiguousBefore 이 날짜 전에는 상시이면서 가끔 픽업 대상이기도 했던 아이템. 그 전 기록은 판정하지 않는다
     *                        (원신 초기 무기 배너는 상시 5성 무기를 픽업으로 걸기도 했다)
     */
    public record StandardItem(String id, ItemKind kind, List<String> names, LocalDate since, boolean ambiguous, LocalDate ambiguousBefore) {
    }

    /**
     * @param allowedHostSuffixes 뽑기 기록 URL로 허용할 호스트 (SSRF 방지용 화이트리스트)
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
