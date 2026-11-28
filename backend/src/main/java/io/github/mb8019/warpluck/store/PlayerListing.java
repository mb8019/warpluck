package io.github.mb8019.warpluck.store;

/**
 * 저장한 계정이 운 비교 목록에 어떻게 올라 있는지.
 *
 * @param listed 목록에 올렸는지
 * @param memo   목록에서 UID 아래에 보여 줄 메모 (없으면 null)
 * @param key    목록에서 이 계정을 가리키는 무작위 이름 (아직 붙이지 않았으면 null: 목록을 낼 때 붙는다)
 */
public record PlayerListing(boolean listed, String memo, String key) {

    /** 저장한 계정이 없을 때 */
    public static final PlayerListing NONE = new PlayerListing(false, null, null);
}
