package io.github.mb8019.warpluck.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * @param fullHistory 계정의 첫 뽑기부터 기록이 다 있으면 true (가입 6개월 이내 등). 생략하면 false
 */
public record AnalyzeRequest(
        @NotBlank @Size(max = 8192) String url,
        Boolean fullHistory) {

    public AnalyzeRequest {
        // Jackson 3는 빠진 primitive 필드를 오류로 처리하므로 박싱 타입으로 받고 기본값을 채운다
        if (fullHistory == null) {
            fullHistory = false;
        }
    }
}
