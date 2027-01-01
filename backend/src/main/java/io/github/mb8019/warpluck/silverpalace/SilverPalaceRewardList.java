package io.github.mb8019.warpluck.silverpalace;

import java.time.Instant;
import java.util.List;

/**
 * 실버 팰리스 공식 유튜브 게시물에서 찾은 보상 소식 (새 글부터)
 *
 * @param rewards   아직 받을 수 있는 것 (기한이 지난 것은 뺀다)
 * @param checkedAt 마지막으로 받은 때 (아직 못 받았으면 null)
 * @param stale     최근 확인에 실패해서 예전에 받은 것을 보여 주는 중인지
 */
public record SilverPalaceRewardList(List<Reward> rewards, Instant checkedAt, boolean stale) {

    /**
     * 보상 글 하나
     *
     * @param id       유튜브 게시물 번호
     * @param kind     mail(우편 보상), event(이벤트 보상), code(리딤코드), giveaway(추첨)
     * @param title    글의 첫 줄 (영어 그대로)
     * @param items    보상 ("리액터 결정 ×300". 개수가 글에 없으면 이름만)
     * @param codes    글에 적힌 리딤코드
     * @param postedAt 올라온 때 (유튜브가 "1 day ago"로만 알려 줘서 어림)
     * @param from     받을 수 있게 되는 때 (글에 없으면 null)
     * @param until    받을 수 있는 마지막 때 (글에 없으면 null)
     * @param url      유튜브 게시물
     */
    public record Reward(String id, String kind, String title, List<String> items, List<String> codes, Instant postedAt, Instant from,
            Instant until, String url) {
    }
}
