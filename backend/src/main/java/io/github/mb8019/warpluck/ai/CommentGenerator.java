package io.github.mb8019.warpluck.ai;

import io.github.mb8019.warpluck.analysis.LuckSummary;

public interface CommentGenerator {

    GeneratedComment generate(LuckSummary summary);
}
