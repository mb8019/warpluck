package io.github.mb8019.warpluck.endgame;

import java.time.Instant;
import java.util.List;

/**
 * 한 게임의 고난이도 콘텐츠 기수 일정 (시작 순)
 *
 * @param seasons   공지에서 읽은 기수 (끝난 지 오래된 것은 뺀다)
 * @param checkedAt 마지막으로 받은 때 (아직 못 받았으면 null)
 * @param stale     최근 확인에 실패해서 예전에 받은 것을 보여 주는 중인지
 */
public record EndgameSchedule(String game, List<Season> seasons, Instant checkedAt, boolean stale) {

    /**
     * 기수 하나
     *
     * @param mode     moc(혼돈의 기억), pf(허구 이야기), as(종말의 환영), aa(이상 중재, 버전마다)
     * @param title    콘텐츠 이름 (예: 혼돈의 기억)
     * @param name     기수 이름 (예: 칠흑의 잔음)
     * @param startsAt 열리는 때
     * @param endsAt   닫히는 때 (이때부터 열리지 않는다). 이상 중재는 다음 버전 날짜를 아직 모르면 null
     */
    public record Season(String mode, String title, String name, Instant startsAt, Instant endsAt) {
    }
}
