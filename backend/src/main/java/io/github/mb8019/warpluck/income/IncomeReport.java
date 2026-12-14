package io.github.mb8019.warpluck.income;

import java.time.Instant;
import java.util.List;

/**
 * 한 게임의 버전마다 모이는 뽑기 재화. 서버는 항목(얼마를, 언제마다)만 주고, 더하는 것은 화면이 한다
 * (월정액을 샀는지, 이미 받은 것, 오늘부터 셀지에 따라 달라져서).
 *
 * @param currency  재화 이름 (성옥)
 * @param ticket    뽑기 한 번인 티켓 이름 (별의 궤도 전용티켓)
 * @param pullCost  뽑기 한 번에 드는 재화 (160)
 * @param reset     날마다·주마다 받는 것이 새로 열리는 때
 * @param versions  버전 (새것 먼저. 맨 앞은 아직 열리지 않은 다음 버전의 어림일 수 있다)
 * @param checkedAt 공지를 마지막으로 받은 때 (아직 못 받았으면 null)
 * @param stale     최근 확인에 실패해서 예전에 받은 것을 보여 주는 중인지
 */
public record IncomeReport(String game, String currency, String ticket, int pullCost, Reset reset, List<Version> versions, Instant checkedAt,
        boolean stale) {

    /**
     * @param offsetHours 서버 시간이 UTC보다 빠른 시간 (아시아 서버 8)
     * @param hour        하루가 바뀌는 서버 시각 (4시)
     * @param weekday     주가 바뀌는 요일 (1 = 월요일)
     */
    public record Reset(int offsetHours, int hour, int weekday) {
    }

    /**
     * @param version        "4.7"
     * @param name           버전 이름 (모르면 빈 글)
     * @param startsAt       업데이트 점검이 시작하는 때
     * @param endsAt         다음 버전 점검이 시작하는 때
     * @param upcoming       아직 공지가 없는 다음 버전인지 (항목이 모두 어림이다)
     * @param estimatedEnd   끝나는 때를 6주로 어림했는지
     * @param detailed       이벤트·스토리 성옥을 따로 조사해 넣은 버전인지 (아니면 지난 버전 평균)
     * @param asOf           조사한 날 (yyyy-MM-dd. 조사한 것이 없으면 null)
     */
    public record Version(String version, String name, Instant startsAt, Instant endsAt, boolean upcoming, boolean estimatedEnd, boolean detailed,
            String asOf, List<Item> items) {
    }

    /**
     * 수입 한 줄
     *
     * @param group    routine(날마다·주마다), endgame(고난이도), event(버전 이벤트), story(스토리), explore(탐사·업적), gift(보상·선물),
     *                 paid(돈을 쓰면), extra(고르면 더하는 것)
     * @param kind     daily(날마다), weekly(주마다), monthly(달마다 1일), once(한 번)
     * @param jade     한 번에 받는 재화
     * @param tickets  한 번에 받는 티켓
     * @param paid     monthly(월정액), pass(패스), 아니면 null
     * @param basis    fixed(게임 규칙·공지의 글), wiki(위키에 적힌 합계), estimate(어림)
     * @param optional 고르면 더하는 것인지 (기본은 빼고 센다)
     * @param startsAt 받을 수 있게 되는 때 (버전 처음부터면 null)
     * @param endsAt   못 받게 되는 때 (버전이 끝나도 남으면 null)
     * @param levels   얼마나 깨는지에 따라 달라지는 양 (고난이도. 없으면 빈 목록)
     */
    public record Item(String id, String group, String label, String kind, int jade, int tickets, String paid, String basis, boolean optional,
            Instant startsAt, Instant endsAt, String note, List<Level> levels) {
    }

    public record Level(String label, int jade) {
    }
}
