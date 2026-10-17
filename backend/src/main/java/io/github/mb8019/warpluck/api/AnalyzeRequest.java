package io.github.mb8019.warpluck.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * @param fullHistory 계정의 첫 워프부터 기록이 다 있으면 true (가입 6개월 이내 등)
 */
public record AnalyzeRequest(
        @NotBlank @Size(max = 8192) String url,
        boolean fullHistory) {
}
