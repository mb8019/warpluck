package io.github.mb8019.warpluck.health;

import java.time.Instant;
import java.util.List;

/**
 * 서버가 바깥에서 받아 두는 목록들의 상태 (리딤코드·쿠폰, 특별방송, 미래시, 고난이도 일정, 림버스·길티기어 소식).
 *
 * @param feeds       목록마다 한 줄
 * @param generatedAt 이 상태를 본 때 (아직 한 번도 보지 않았으면 null)
 */
public record FeedStatus(List<Feed> feeds, Instant generatedAt) {

    /**
     * 목록 하나
     *
     * @param id        짧은 이름 (예: codes-genshin)
     * @param label     화면·알림에 쓰는 이름 (예: 원신 리딤코드)
     * @param enabled   서버 설정에서 켜 둔 기능인지 (꺼 둔 기능은 못 받는 것으로 치지 않는다)
     * @param checkedAt 마지막으로 받은 때 (서버를 켠 뒤로 받은 적이 없으면 null)
     * @param stale     최근 확인에 실패해서 예전에 받은 것을 보여 주는 중인지
     * @param downSince 못 받기 시작한 것을 처음 본 때 (잘 받고 있으면 null)
     */
    public record Feed(String id, String label, boolean enabled, Instant checkedAt, boolean stale, Instant downSince) {

        /** 켜 둔 기능인데 지금 받지 못하고 있는지 (예전 것을 보여 주는 중이거나, 서버를 켠 뒤로 한 번도 받지 못했다) */
        public boolean failing() {
            return enabled && (stale || checkedAt == null);
        }
    }
}
