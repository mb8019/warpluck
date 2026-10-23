package io.github.mb8019.warpluck.gacha;

/**
 * 유저가 붙여넣은 기록 링크. 회사마다 모양과 기록을 받는 방법이 다르다.
 * 둘 다 인증 값(authkey, record_id)이 들어 있어서 저장하거나 로그에 남기지 않는다.
 */
public sealed interface GachaLink permits GachaUrl, KuroLink {
}
