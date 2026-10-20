package io.github.mb8019.warpluck.analysis;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * AI 코멘트의 입력. 서버가 계산한 숫자만 담고, AI는 이 값을 해설만 한다.
 * 클라이언트가 그대로 돌려보내므로 범위를 검증하고, record라 그대로 캐시 키로 쓴다.
 */
public record LuckSummary(
        @NotBlank @Size(max = 20) String game,
        @NotBlank @Size(max = 10) String pullTerm,
        @NotBlank @Size(max = 10) String topRarityLabel,
        @DecimalMin("0") @DecimalMax("100") Double overallTopPercent,
        // 운을 계산하는 배너 수 (젠레스 6개)보다 조금 넉넉하게 둔다
        @NotNull @Size(max = 8) List<@Valid @NotNull PoolSummary> pools) {

    public record PoolSummary(
            @NotBlank @Size(max = 20) String banner,
            @Min(0) @Max(100_000) int totalPulls,
            @Min(0) @Max(10_000) int fiveStars,
            @Min(0) @Max(90) int currentPity,
            Boolean guaranteed,
            // 기록이 빠진 계정은 천장보다 긴 구간이 나올 수 있어서, 서버가 만든 값이 막히지 않게 넉넉히 둔다
            @DecimalMin("1") @DecimalMax("1000") Double averagePity,
            @DecimalMin("1") @DecimalMax("90") Double expectedAveragePity,
            @DecimalMin("0") @DecimalMax("100") Double topPercent,
            @Valid FiftyFiftySummary fiftyFifty,
            @Valid Highlight luckiest,
            @Valid Highlight unluckiest) {
    }

    public record FiftyFiftySummary(
            @Min(0) @Max(10_000) int played,
            @Min(0) @Max(10_000) int won,
            @DecimalMin("0") @DecimalMax("100") double topPercent) {

        /** 이긴 횟수가 판정 횟수보다 많으면 해설이 말이 안 된다 */
        @AssertTrue
        boolean isConsistent() {
            return won <= played;
        }
    }

    public record Highlight(
            @NotBlank @Size(max = 40) String name,
            @Min(1) @Max(1000) int pity) {
    }
}
