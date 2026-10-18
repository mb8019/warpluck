package io.github.mb8019.warpluck.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.anthropic.client.AnthropicClient;
import com.anthropic.errors.AnthropicIoException;
import com.anthropic.models.beta.messages.BetaContentBlock;
import com.anthropic.models.beta.messages.BetaMessage;
import com.anthropic.models.beta.messages.BetaOutputConfig;
import com.anthropic.models.beta.messages.BetaStopReason;
import com.anthropic.models.beta.messages.BetaTextBlock;
import com.anthropic.models.beta.messages.MessageCreateParams;

import io.github.mb8019.warpluck.TestFixtures;
import io.github.mb8019.warpluck.analysis.LuckSummary;
import tools.jackson.databind.json.JsonMapper;

class ClaudeCommentGeneratorTest {

    private static final LuckSummary SUMMARY = new LuckSummary("붕괴: 스타레일", "워프", "5성", 12.3, List.of());

    private final AnthropicClient client = mock(AnthropicClient.class, RETURNS_DEEP_STUBS);
    private final ClaudeCommentGenerator generator = new ClaudeCommentGenerator(
            client, TestFixtures.properties().ai(), JsonMapper.builder().build(), new TemplateCommentGenerator());

    @Test
    void sendsOnlyComputedStatsAndReturnsModelText() {
        BetaMessage response = responseWith(Optional.of(BetaStopReason.END_TURN), "운이 좋으시네요!");
        when(client.beta().messages().create(any(MessageCreateParams.class))).thenReturn(response);

        GeneratedComment comment = generator.generate(SUMMARY);

        assertThat(comment).isEqualTo(new GeneratedComment("운이 좋으시네요!", GeneratedComment.CLAUDE));
        ArgumentCaptor<MessageCreateParams> captor = ArgumentCaptor.forClass(MessageCreateParams.class);
        verify(client.beta().messages()).create(captor.capture());
        MessageCreateParams params = captor.getValue();
        assertThat(params.model().asString()).isEqualTo("claude-opus-5-5");
        assertThat(params.outputConfig()).map(BetaOutputConfig::effort).contains(Optional.of(BetaOutputConfig.Effort.LOW));
        assertThat(params.fallbacks()).hasValueSatisfying(fallbacks -> assertThat(fallbacks.isDefault()).isTrue());
        assertThat(params.betas().orElseThrow()).extracting(Object::toString).contains("server-side-fallback-2026-07-01");
    }

    @Test
    void fallsBackToTemplateWhenRequestFails() {
        when(client.beta().messages().create(any(MessageCreateParams.class))).thenThrow(new AnthropicIoException("network"));

        GeneratedComment comment = generator.generate(SUMMARY);

        assertThat(comment.source()).isEqualTo(GeneratedComment.FALLBACK);
        assertThat(comment.text()).contains("상위 12.3%");
    }

    @Test
    void fallsBackToTemplateWhenModelDeclines() {
        BetaMessage response = responseWith(Optional.of(BetaStopReason.REFUSAL), "");
        when(client.beta().messages().create(any(MessageCreateParams.class))).thenReturn(response);

        assertThat(generator.generate(SUMMARY).source()).isEqualTo(GeneratedComment.FALLBACK);
    }

    private static BetaMessage responseWith(Optional<BetaStopReason> stopReason, String text) {
        BetaTextBlock textBlock = mock(BetaTextBlock.class);
        when(textBlock.text()).thenReturn(text);
        BetaContentBlock block = mock(BetaContentBlock.class);
        when(block.text()).thenReturn(Optional.of(textBlock));
        BetaMessage message = mock(BetaMessage.class);
        when(message.stopReason()).thenReturn(stopReason);
        when(message.content()).thenReturn(List.of(block));
        return message;
    }
}
