package io.github.mb8019.warpluck.codes;

import io.github.mb8019.warpluck.game.Game;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RewardNamesTest {

    @Test
    void writesEveryShapeAsNameThenCount() {
        assertThat(RewardNames.korean(Game.GENSHIN, List.of("Primogems x60", "60 Primogems", "Primogem ×60", "60x Primogems", "Primogems*60")))
                .containsOnly("원석 ×60");
        // 천 단위 쉼표는 있든 없든 넣어서 보여 준다
        assertThat(RewardNames.korean(Game.GENSHIN, List.of("Mora x10000", "Mora ×10,000", "5 Hero's Wit")))
                .containsExactly("모라 ×10,000", "모라 ×10,000", "영웅의 경험 ×5");
    }

    @Test
    void usesTheGamesOwnKoreanNames() {
        // 사이트에 영어로 보이던 것들 (2026-11-27)
        assertThat(RewardNames.korean(Game.GENSHIN, List.of("Adventurer's Experience ×10", "Fine Enhancement Ore ×5",
                "Jueyun Chili Chicken ×5", "Stir-Fried Fish Noodles ×5")))
                .containsExactly("모험가의 경험 ×10", "정제용 광물 ×5", "절운고추 치킨 ×5", "생선 볶음면 ×5");
        assertThat(RewardNames.korean(Game.STAR_RAIL, List.of("Stellar Jade x100", "Traveler's Guide x4", "Bottled Soda x5", "Credit x50,000",
                "Aeon Balloon ×2", "Fuel x1", "Heroic Variable x1")))
                .containsExactly("성옥 ×100", "여행 가이드 ×4", "해피 워터 ×5", "신용 포인트 ×50,000", "에이언즈 풍선 ×2", "연료 ×1", "영웅 변수 ×1");
        assertThat(RewardNames.korean(Game.ZZZ, List.of("Polychrome x50", "Official Investigator Log x2", "W-Engine Power Supply x3",
                "Bangboo Algorithm Module x1", "Dennies x30000", "2 Senior Investigator Logs", "W-Engine Energy Modules ×3")))
                .containsExactly("폴리크롬 ×50", "정규 조사원 기록 ×2", "변조 W-엔진 전원 ×3", "Bangboo 알고리즘 모듈 ×1", "데니 ×30,000",
                        "선임 조사원 기록 ×2", "W-엔진 에너지 모듈 ×3");
    }

    @Test
    void namesAreMatchedWhateverTheCaseOrQuotes() {
        assertThat(RewardNames.korean(Game.GENSHIN, List.of("hero’s wit x3", "ADVENTURER'S EXPERIENCE x2")))
                .containsExactly("영웅의 경험 ×3", "모험가의 경험 ×2");
    }

    @Test
    void splitsJoinedRewardsOnlyWhenBothSidesHaveACount() {
        assertThat(RewardNames.korean(Game.STAR_RAIL, List.of("60 Stellar Jade and one fuel")))
                .containsExactly("성옥 ×60", "연료 ×1");
        // 이름에 and가 들어간 아이템은 쪼개지 않는다 (원신 음식 "Fish and Chips")
        assertThat(RewardNames.korean(Game.GENSHIN, List.of("Fish and Chips x2", "Bread and Butter"))).containsExactly("피시 앤 칩스 ×2", "Bread and Butter");
    }

    @Test
    void unknownNamesStayAsTheyCame() {
        assertThat(RewardNames.korean(Game.GENSHIN, List.of("Geode of Replication ×160", "Some Brand New Thing")))
                .containsExactly("Geode of Replication ×160", "Some Brand New Thing");
        // 설명이 붙어 수량을 읽지 못해도 자주 나오는 재화 이름은 바꾼다
        assertThat(RewardNames.korean(Game.GENSHIN, List.of("Primogems x60 (Asia server only)"))).containsExactly("원석 x60 (Asia server only)");
        // 숫자에 붙은 글자는 수량이 아니다
        assertThat(RewardNames.korean(Game.STAR_RAIL, List.of("4-Star Light Cone"))).containsExactly("4-Star Light Cone");
    }

    @Test
    void dropsTextThatSaysNothing() {
        assertThat(RewardNames.korean(Game.STAR_RAIL, Arrays.asList("Free items", "  ", null, "Unknown", "?", "Stellar Jade x50")))
                .containsExactly("성옥 ×50");
    }

    @Test
    void wutheringWavesKeepsItsOwnNames() {
        assertThat(RewardNames.korean(Game.WUTHERING_WAVES, List.of("50 Astrite", "2 Premium Resonance Potion", "15,000 Shell Credit",
                "Astrite*100", "Advanced Sealed Tube*3")))
                .containsExactly("별의 소리 ×50", "특급 공명 촉진제 ×2", "클램 코인 ×15,000", "별의 소리 ×100", "고급 비밀음파 통 ×3");
        // 설정에 한국어로 넣은 보상은 그대로
        assertThat(RewardNames.korean(Game.WUTHERING_WAVES, List.of("별의 소리 100개"))).containsExactly("별의 소리 100개");
    }
}
