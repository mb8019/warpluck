package io.github.mb8019.warpluck.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import io.github.mb8019.warpluck.TestFixtures;
import io.github.mb8019.warpluck.analysis.LuckSummary;
import io.github.mb8019.warpluck.config.UserFacingException;

class CommentServiceTest {

    private final AtomicInteger calls = new AtomicInteger();

    private CommentService serviceReturning(String source) {
        CommentGenerator generator = summary -> {
            calls.incrementAndGet();
            return new GeneratedComment("코멘트", source);
        };
        // 테스트 설정은 IP당 분당 2회
        return new CommentService(generator, TestFixtures.properties());
    }

    private static LuckSummary summary(double top) {
        return new LuckSummary("붕괴: 스타레일", "워프", "5성", top, List.of());
    }

    @Test
    void sameSummaryIsServedFromCacheWithoutCountingTowardsLimit() {
        CommentService service = serviceReturning(GeneratedComment.CLAUDE);

        for (int i = 0; i < 5; i++) {
            service.comment(summary(10.0), "1.1.1.1");
        }

        assertThat(calls).hasValue(1);
    }

    @Test
    void limitsNewGenerationsPerClient() {
        CommentService service = serviceReturning(GeneratedComment.CLAUDE);
        service.comment(summary(1.0), "1.1.1.1");
        service.comment(summary(2.0), "1.1.1.1");

        assertThatThrownBy(() -> service.comment(summary(3.0), "1.1.1.1")).isInstanceOf(UserFacingException.class);
        assertThat(service.comment(summary(3.0), "2.2.2.2").text()).isEqualTo("코멘트");
    }

    @Test
    void fallbackCommentsAreRetriedNextTime() {
        CommentService service = serviceReturning(GeneratedComment.FALLBACK);
        service.comment(summary(10.0), "1.1.1.1");
        service.comment(summary(10.0), "1.1.1.1");

        assertThat(calls).hasValue(2);
    }

    @Test
    void templateMentionsPercentileAndFiftyFifty() {
        LuckSummary summary = new LuckSummary("붕괴: 스타레일", "워프", "5성", 7.1, List.of(new LuckSummary.PoolSummary(
                "캐릭터 이벤트 워프", 300, 5, 12, true, 45.0, 62.3, 7.1,
                new LuckSummary.FiftyFiftySummary(4, 3, 18.8), null, null)));

        String text = new TemplateCommentGenerator().text(summary);

        assertThat(text).contains("상위 7.1%", "4번 중 3번", "캐릭터 이벤트 워프는 다음 5성이 픽업 확정이에요.");

        // 운이 나빠도 사실만 말한다 (위로하는 말을 덧붙이지 않는다)
        LuckSummary zzz = new LuckSummary("젠레스 존 제로", "신호 탐색", "S급", 80.0, List.of());
        assertThat(new TemplateCommentGenerator().text(zzz)).isEqualTo("종합 상위 80.0%로 평균보다 운이 나쁜 편이에요.");
        assertThat(new TemplateCommentGenerator().text(new LuckSummary("원신", "기원", "5성", null, List.of())))
                .isEqualTo("아직 운을 계산할 5성 기록이 없어요.");
    }
}
