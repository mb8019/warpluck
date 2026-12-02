package io.github.mb8019.warpluck.maplestory;

import java.util.List;

/**
 * 스타포스 강화 기록 (방문자의 넥슨 키로 그때 한 번 받은 것. 서버에 남기지 않는다).
 * 넥슨이 적어 준 말("파괴 방지 적용" 등)은 서버가 읽어서 단순한 값으로 바꿔 주고, 확률 계산은 화면이 한다.
 *
 * @param from      받은 첫날 (한국 날짜)
 * @param to        받은 마지막 날
 * @param attempts  강화 시도들
 * @param truncated 하루의 시도가 너무 많아 다 받지 못했으면 true
 * @param unread    별 수를 읽지 못해 뺀 시도 수
 */
public record StarforceHistory(String from, String to, List<Attempt> attempts, boolean truncated, int unread) {

    /**
     * 강화 시도 하나. 캐릭터 이름과 월드는 넣지 않는다.
     *
     * @param at        강화한 때 (ISO)
     * @param before    시도 전 별
     * @param after     시도 뒤 별
     * @param result    success · keep(실패, 별 유지) · drop(실패, 별 하락) · destroy
     * @param starCatch 스타캐치에 성공했는지: yes · no · unknown
     * @param guard     파괴 방지를 썼는지: yes · no · unknown
     * @param sure      성공이 확정이었는지(5·10·15성 100% 이벤트, 찬스 타임): yes · no · unknown
     * @param cut       이벤트로 파괴 확률이 줄어든 비율(%). 없으면 0, 읽지 못했으면 null
     * @param skip      기댓값과 견줄 수 없는 까닭: superior(슈페리얼 장비) · scroll(강화권 등) · shield(프로텍트 실드 등) · unknown, 없으면 null
     * @param item      장비 이름
     */
    public record Attempt(String at, int before, int after, String result, String starCatch, String guard, String sure, Double cut, String skip, String item) {
    }
}
