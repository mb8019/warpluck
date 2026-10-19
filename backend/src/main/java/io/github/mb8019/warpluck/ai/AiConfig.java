package io.github.mb8019.warpluck.ai;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.anthropic.client.okhttp.AnthropicOkHttpClient;

import io.github.mb8019.warpluck.config.WarpLuckProperties;
import tools.jackson.databind.ObjectMapper;

@Configuration
public class AiConfig {

    private static final Logger log = LoggerFactory.getLogger(AiConfig.class);

    /** API 키가 없으면 템플릿 코멘트로 동작해서 키 없이도 로컬 실행·데모가 가능하다 */
    @Bean
    CommentGenerator commentGenerator(WarpLuckProperties properties, ObjectMapper objectMapper) {
        WarpLuckProperties.Ai ai = properties.ai();
        TemplateCommentGenerator template = new TemplateCommentGenerator();
        if (!ai.enabled()) {
            log.info("ANTHROPIC_API_KEY is not set: using template comments");
            return template;
        }
        log.info("AI comments enabled with model {}", ai.model());
        return new ClaudeCommentGenerator(
                AnthropicOkHttpClient.builder().apiKey(ai.apiKey()).build(),
                ai,
                objectMapper,
                template);
    }
}
