package io.github.mb8019.warpluck.ai;

import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.anthropic.client.AnthropicClient;
import com.anthropic.errors.AnthropicException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.errors.RateLimitException;
import com.anthropic.models.beta.messages.BetaMessage;
import com.anthropic.models.beta.messages.BetaOutputConfig;
import com.anthropic.models.beta.messages.BetaStopReason;
import com.anthropic.models.beta.messages.BetaTextBlock;
import com.anthropic.models.beta.messages.MessageCreateParams;

import io.github.mb8019.warpluck.analysis.LuckSummary;
import io.github.mb8019.warpluck.config.WarpLuckProperties;
import tools.jackson.databind.ObjectMapper;

/**
 * 계산이 끝난 통계 JSON을 Claude에게 넘겨 해설 문장만 받는다. 숫자는 절대 모델이 만들지 않게 한다.
 * 실패하면 템플릿 코멘트로 대체해서 화면이 깨지지 않게 한다.
 */
public class ClaudeCommentGenerator implements CommentGenerator {

    static final String SYSTEM_PROMPT = """
            너는 호요버스 게임(원신, 붕괴: 스타레일, 젠레스 존 제로)의 뽑기 기록을 해설하는 유쾌한 해설자야.
            입력은 서버가 확률 모델로 계산한 통계 JSON이고, 필드 의미는 다음과 같아.
            - game, pullTerm, topRarityLabel: 게임 이름, 그 게임에서 뽑기를 부르는 말(기원·워프·신호 탐색), 최고 등급 이름(5성·S급). 해설에서 이 용어를 그대로 써.
            - overallTopPercent: 전체 운이 상위 몇 %인지. 작을수록 운이 좋아.
            - pools[].banner: 배너 이름.
            - pools[].averagePity, expectedAveragePity: 최고 등급 하나를 얻는 데 든 평균 횟수와 확률상 기대 평균.
            - pools[].topPercent: 그 배너에서의 운이 상위 몇 %인지.
            - pools[].fiftyFifty: 픽업 판정 횟수(played), 이긴 횟수(won), 그 결과의 상위 %.
            - pools[].luckiest, unluckiest: 가장 빨리, 가장 늦게 나온 최고 등급과 그때의 횟수.
            - pools[].currentPity, guaranteed: 지금 진행 중인 횟수와 다음 최고 등급의 픽업 확정 여부.

            규칙:
            - JSON에 있는 숫자만 인용하고, 새로운 숫자나 확률이나 순위를 지어내지 마.
            - null이거나 없는 값은 언급하지 마.
            - 한국어 존댓말로 3~4문장, 300자 이내의 평문으로 써. 마크다운, 목록, 이모지는 쓰지 마.
            - 운이 좋으면 신나게 축하하고, 나쁘면 놀리지 말고 위로와 응원으로 마무리해.
            - 과금이나 결제를 권하지 마.
            """;


    private static final Logger log = LoggerFactory.getLogger(ClaudeCommentGenerator.class);
    private static final String REFUSAL_FALLBACK_BETA = "server-side-fallback-2026-07-01";

    private final AnthropicClient client;
    private final WarpLuckProperties.Ai properties;
    private final ObjectMapper objectMapper;
    private final TemplateCommentGenerator fallback;

    public ClaudeCommentGenerator(
            AnthropicClient client,
            WarpLuckProperties.Ai properties,
            ObjectMapper objectMapper,
            TemplateCommentGenerator fallback) {
        this.client = client;
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.fallback = fallback;
    }

    @Override
    public GeneratedComment generate(LuckSummary summary) {
        MessageCreateParams.Builder params = MessageCreateParams.builder()
                .model(properties.model())
                .maxTokens(properties.maxTokens())
                .system(SYSTEM_PROMPT)
                // 짧은 해설이라 깊게 생각할 필요가 없다
                .outputConfig(BetaOutputConfig.builder().effort(BetaOutputConfig.Effort.LOW).build())
                .addUserMessage(objectMapper.writeValueAsString(summary));
        if (properties.refusalFallback()) {
            // 안전 분류기가 드물게 거절하면 서버가 다른 모델로 이어서 답하게 한다
            params.addBeta(REFUSAL_FALLBACK_BETA).fallbacksDefault();
        }

        BetaMessage response;
        try {
            response = client.beta().messages().create(params.build());
        } catch (RateLimitException e) {
            log.warn("Claude rate limited, using template comment");
            return fallbackOf(summary);
        } catch (AnthropicServiceException e) {
            log.warn("Claude returned status {}, using template comment", e.statusCode());
            return fallbackOf(summary);
        } catch (AnthropicException e) {
            log.warn("Claude request failed ({}), using template comment", e.getClass().getSimpleName());
            return fallbackOf(summary);
        }

        if (response.stopReason().map(BetaStopReason.REFUSAL::equals).orElse(false)) {
            log.warn("Claude declined the request, using template comment");
            return fallbackOf(summary);
        }
        String text = response.content().stream()
                .flatMap(block -> block.text().stream())
                .map(BetaTextBlock::text)
                .collect(Collectors.joining())
                .strip();
        if (text.isEmpty()) {
            log.warn("Claude returned no text (stop reason {}), using template comment", response.stopReason().orElse(null));
            return fallbackOf(summary);
        }
        return new GeneratedComment(text, GeneratedComment.CLAUDE);
    }

    private GeneratedComment fallbackOf(LuckSummary summary) {
        return new GeneratedComment(fallback.text(summary), GeneratedComment.FALLBACK);
    }
}
