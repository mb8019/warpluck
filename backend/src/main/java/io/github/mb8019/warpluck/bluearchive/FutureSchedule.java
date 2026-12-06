package io.github.mb8019.warpluck.bluearchive;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * 블루 아카이브 한국 서버 미래시: 지금 진행 중이거나 앞으로 열릴 이벤트·모집·총력전 등 (몰루로그 정리 기준).
 *
 * @param contents  시작 순서대로
 * @param checkedAt 마지막으로 받은 시각. 받은 적이 없으면 null
 * @param stale     최근 갱신에 실패해서 예전에 받은 일정을 보여 주는 중인지
 */
public record FutureSchedule(List<Content> contents, Instant checkedAt, boolean stale) {

    /** 사이트와 알림에서 다루는 레이드: 총력전, 대결전 (제약해제결전 등은 다루지 않는다) */
    private static final Map<String, String> RAIDS = Map.of("total_assault", "총력전", "elimination", "대결전");

    /** 총력전·대결전이면 그 이름, 아니면 null */
    public static String raidLabel(Content content) {
        return content != null && "raid".equals(content.type()) && content.raidType() != null ? RAIDS.get(content.raidType()) : null;
    }

    /**
     * @param type         event, pickup, raid, main_story 등 (몰루로그 분류 그대로)
     * @param raidType     레이드면 total_assault(총력전), elimination(대결전), unlimit(제약해제결전) 등. 아니면 null
     * @param runType      first(첫 개최), rerun(복각), permanent(상설화) 등
     * @param endAt        끝나는 시각 (정해지지 않았으면 null)
     * @param confirmed    한국 서버 공지로 확정됐는지 (아니면 일본 서버 일정으로 본 예상)
     * @param spoiler      이름이 스토리 스포일러라 가려 보여 줄지
     * @param recruitments 같이 열리는 모집
     */
    public record Content(String id, String name, String type, String raidType, String runType, Instant startAt,
            Instant endAt, boolean confirmed, boolean spoiler, List<String> tags, List<Recruitment> recruitments) {
    }

    /**
     * @param type      usual(상시 학생 픽업), limited(한정), fes(페스), given(이벤트 배포), recollect(리콜렉트) 등
     * @param pickup    픽업 대상인지 (페스 모집에서 함께 나오는 지난 페스 학생은 false)
     * @param rerun     복각인지
     * @param student   학생 이름 (한국어)
     * @param studentId 게임 안 학생 번호 (아이콘을 찾는다). 한국 서버에 아직 없는 학생은 null일 수 있다
     */
    public record Recruitment(String type, boolean pickup, boolean rerun, String student, String studentId, Instant since,
            Instant until) {
    }
}
