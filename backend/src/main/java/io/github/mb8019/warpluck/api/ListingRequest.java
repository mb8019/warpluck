package io.github.mb8019.warpluck.api;

import jakarta.validation.constraints.Size;

/**
 * 저장한 계정을 운 비교 목록에 올릴지와 메모.
 *
 * @param listed 목록에 올릴지
 * @param memo   목록에서 UID 아래에 보여 줄 메모 (비우면 메모 없이). 다듬은 뒤 30자까지 받는다
 */
public record ListingRequest(boolean listed, @Size(max = 200) String memo) {
}
