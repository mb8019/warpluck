package io.github.mb8019.warpluck.ai;

import java.util.ArrayList;
import java.util.List;

import io.github.mb8019.warpluck.analysis.LuckSummary;
import io.github.mb8019.warpluck.config.Josa;

/** API 키가 없거나 Claude 호출이 실패했을 때 쓰는 규칙 기반 코멘트 */
public class TemplateCommentGenerator implements CommentGenerator {

    @Override
    public GeneratedComment generate(LuckSummary summary) {
        return new GeneratedComment(text(summary), GeneratedComment.TEMPLATE);
    }

    String text(LuckSummary summary) {
        List<String> sentences = new ArrayList<>();
        Double top = summary.overallTopPercent();
        if (top == null) {
            sentences.add("아직 운을 계산할 %s 기록이 없어요.".formatted(summary.topRarityLabel()));
        } else if (top <= 5) {
            sentences.add("종합 상위 %.1f%%로 %s 운이 아주 좋은 편이에요.".formatted(top, summary.pullTerm()));
        } else if (top <= 25) {
            sentences.add("종합 상위 %.1f%%로 평균보다 운이 좋은 편이에요.".formatted(top));
        } else if (top <= 50) {
            sentences.add("종합 상위 %.1f%%로 평균보다 조금 운이 좋은 편이에요.".formatted(top));
        } else if (top <= 75) {
            sentences.add("종합 상위 %.1f%%로 평균보다 조금 운이 나쁜 편이에요.".formatted(top));
        } else {
            sentences.add("종합 상위 %.1f%%로 평균보다 운이 나쁜 편이에요.".formatted(top));
        }
        for (LuckSummary.PoolSummary pool : summary.pools()) {
            if (pool.fiftyFifty() != null) {
                sentences.add("%s 픽업 판정은 %d번 중 %d번 이겼어요.".formatted(
                        pool.banner(), pool.fiftyFifty().played(), pool.fiftyFifty().won()));
            }
            if (Boolean.TRUE.equals(pool.guaranteed())) {
                sentences.add("%s 다음 %s 픽업 확정이에요."
                        .formatted(Josa.topic(pool.banner()), Josa.subject(summary.topRarityLabel())));
            }
        }
        return String.join(" ", sentences);
    }
}
