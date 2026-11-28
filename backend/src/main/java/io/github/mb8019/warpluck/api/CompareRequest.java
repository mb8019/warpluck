package io.github.mb8019.warpluck.api;

import java.util.List;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 운을 비교할 계정들.
 *
 * @param keys 운 비교 목록에서 고른 계정의 이름. 서버가 붙인 이름과 같은 모양(URL에 쓸 수 있는 22글자)만 받는다:
 *             다른 글자(제어 문자 등)가 DB 조회까지 가지 않게 한다
 */
public record CompareRequest(@Size(max = 8) List<@NotNull @Pattern(regexp = "[A-Za-z0-9_-]{22}") String> keys) {
}
