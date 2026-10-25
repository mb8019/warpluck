package io.github.mb8019.warpluck.api;

import java.time.Instant;
import java.util.List;

import io.github.mb8019.warpluck.analysis.AnalysisReport;
import io.github.mb8019.warpluck.profile.PlayerProfile;
import io.github.mb8019.warpluck.store.LinkedPlayer;

/**
 * UID로 본 결과.
 *
 * @param profile     공개 프로필 (게임에서 공개하지 않았거나 조회에 실패하면 null)
 * @param report      저장된 기록의 분석 (저장한 적이 없으면 null)
 * @param updatedAt   마지막으로 기록을 저장한 때
 * @param recordCount 저장된 기록 수
 * @param linked      같은 묶음으로 이어진 다른 게임 계정 (세 게임 한 번에 불러와 연결했을 때). 화면이 이 계정들도 같이 불러온다
 */
public record PlayerView(PlayerProfile profile, AnalysisReport report, Instant updatedAt, int recordCount, List<LinkedPlayer> linked) {
}
