package io.github.mb8019.warpluck.account;

/**
 * 로그인한 계정
 *
 * @param id   이 사이트 안에서만 쓰는 무작위 값 (디스코드 계정 번호가 아니다)
 * @param name 디스코드에서 보이는 이름
 */
public record Account(String id, String name) {
}
