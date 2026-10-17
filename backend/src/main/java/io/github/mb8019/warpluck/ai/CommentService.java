package io.github.mb8019.warpluck.ai;

import java.time.Duration;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import io.github.mb8019.warpluck.analysis.LuckSummary;
import io.github.mb8019.warpluck.config.FixedWindowRateLimiter;
import io.github.mb8019.warpluck.config.UserFacingException;
import io.github.mb8019.warpluck.config.WarpLuckProperties;

/** 같은 통계면 저장된 코멘트를 돌려주고, 새로 만들 때만 IP별 요청 제한을 건다 (API 비용 보호). */
@Service
public class CommentService {

    private final CommentGenerator generator;
    private final FixedWindowRateLimiter rateLimiter;
    private final Cache<LuckSummary, GeneratedComment> cache = Caffeine.newBuilder()
            .maximumSize(10_000)
            .expireAfterWrite(Duration.ofHours(24))
            .build();

    public CommentService(CommentGenerator generator, WarpLuckProperties properties) {
        this.generator = generator;
        this.rateLimiter = new FixedWindowRateLimiter(properties.ai().requestsPerMinute());
    }

    public GeneratedComment comment(LuckSummary summary, String clientKey) {
        GeneratedComment cached = cache.getIfPresent(summary);
        if (cached != null) {
            return cached;
        }
        if (!rateLimiter.tryAcquire(clientKey)) {
            throw new UserFacingException(HttpStatus.TOO_MANY_REQUESTS, "AI 코멘트 요청이 너무 많아요. 1분 뒤에 다시 시도해 주세요.");
        }
        GeneratedComment comment = generator.generate(summary);
        // API 오류로 대체된 코멘트는 저장하지 않아야 다음 요청에서 다시 시도한다
        if (!GeneratedComment.FALLBACK.equals(comment.source())) {
            cache.put(summary, comment);
        }
        return comment;
    }
}
