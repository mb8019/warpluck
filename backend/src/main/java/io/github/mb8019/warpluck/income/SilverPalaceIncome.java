package io.github.mb8019.warpluck.income;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * 실버 팰리스 한 버전 동안 새로 얻는 리액터 결정과 한정 개막 탄환.
 * 공식 공지에 글(과 일정표 그림)로 적힌 숫자만 넣는다: 날마다·주마다 받는 양, 이벤트·스토리 보상, 월정액은 공지에 숫자가 없어서 아직 없다
 * (화면이 그렇게 알린다). 버전 기간도 공지에서 옮겨 적은 것이라 바깥에 묻지 않는다. 숫자가 더 알려지면 여기와 자료 파일에 더한다.
 */
final class SilverPalaceIncome {

    static final String GAME = "silverpalace";
    /** 개막 한 번에 드는 리액터 결정 (뽑기 계획과 같은 값) */
    static final int PULL_COST = 160;
    /** 탐정의 지령 유료 「진리의 여정」: 리액터 결정 680, 판별 탄환 5 (공지 282) */
    static final int PASS = 680;
    static final int PASS_TICKETS = 5;
    /** 서버 시간(UTC+8) 4시, 월요일 (공지 282의 초기화 시각) */
    private static final IncomeReport.Reset RESET = new IncomeReport.Reset(8, 4, 1);
    /** 공지에서 옮긴 버전 (새것 먼저). 1.0: 2026/12/14 12:00(KST) 정식 출시 ~ 2027/01/25 06:59(KST) (버전 일정표) */
    private static final List<GameVersion> VERSIONS = List.of(
            new GameVersion(100, "1.0", "", Instant.parse("2026-12-14T03:00:00Z"), Instant.parse("2027-01-24T22:00:00Z"), false, List.of()));

    private SilverPalaceIncome() {
    }

    static IncomeReport report(IncomeTable table) {
        List<IncomeReport.Version> versions = new ArrayList<>();
        for (GameVersion version : VERSIONS) {
            IncomeTable.Entry entry = table.of(version.label());
            List<IncomeReport.Item> items = new ArrayList<>();
            if (entry != null) {
                items.addAll(entry.items());
            }
            if (version.label().equals("1.0")) {
                items.add(new IncomeReport.Item("paid-pass", "paid", "탐정의 지령 「진리의 여정」 (유료 패스)", "once", PASS, PASS_TICKETS, "pass", "fixed", false, null,
                        null, "리액터 결정 680과 판별 탄환 5예요. 「진리의 청사진」으로 사면 600을 더 받아요", List.of()));
            }
            versions.add(new IncomeReport.Version(version.label(), version.name(), version.startsAt(), version.endsAt(), false, false, entry != null,
                    entry == null ? null : entry.asOf(), List.copyOf(items)));
        }
        return new IncomeReport(GAME, "리액터 결정", "판별 탄환·추리 탄환", PULL_COST, RESET, List.copyOf(versions), null, false);
    }
}
