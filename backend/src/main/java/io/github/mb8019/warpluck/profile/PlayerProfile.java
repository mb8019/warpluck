package io.github.mb8019.warpluck.profile;

/**
 * Enka.Network 공개 프로필에서 읽은 정보. 게임 안에서 프로필 공개를 켠 계정만 나온다.
 *
 * @param levelLabel 게임마다 다른 계정 레벨 이름 (모험 등급 / 개척 레벨 / 인터노트 레벨)
 */
public record PlayerProfile(String nickname, Integer level, String levelLabel, String signature) {
}
