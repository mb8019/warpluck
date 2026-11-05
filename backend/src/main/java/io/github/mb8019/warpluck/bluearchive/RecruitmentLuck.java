package io.github.mb8019.warpluck.bluearchive;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.springframework.http.HttpStatus;

import io.github.mb8019.warpluck.analysis.AnalysisService;
import io.github.mb8019.warpluck.analysis.FiftyFifty;
import io.github.mb8019.warpluck.analysis.LuckScore;
import io.github.mb8019.warpluck.analysis.PityAnalyzer;
import io.github.mb8019.warpluck.config.UserFacingException;
import io.github.mb8019.warpluck.luck.BannerModel;
import io.github.mb8019.warpluck.luck.LuckCalculator;

/**
 * 블루 아카이브 모집 스택(한국 서버 11/10 개편 뒤) 기준 가챠운.
 *
 * <p>공지 기준 구조: 모집 1회마다 스택이 1 쌓이고, 100번째에는 ★3이 확정이며 그중 50%로 픽업 학생,
 * 200번째에는 픽업 학생이 확정이다. 픽업 학생이 나오면 스택이 0으로 돌아간다. 그 밖의 모집에서 픽업 학생이 나올 확률은
 * 학생당 0.7%로 본다 (페스 모집은 ★3 전체 확률만 6%로 오르고 픽업 학생 확률은 같다). 일반 모집 스택(픽업 모집)과 한정 픽업 스택
 * (공지의 특별 스택: 한정(특별) 픽업·페스 모집)은 따로 쌓이지만 구조가 같아서 같은 모델로 계산하고, 종합은 다른 게임의 배너 종합과 같은 방법으로 합친다.
 */
public final class RecruitmentLuck {

    public static final double PICKUP_RATE = 0.007;
    public static final int HALF_PITY = 100;
    public static final int HARD_PITY = 200;
    /** 스택마다 받을 수 있는 기록 수 (계산량을 묶는다) */
    static final int MAX_PICKUPS = 100;
    static final BannerModel MODEL = new BannerModel(PICKUP_RATE, HARD_PITY, 0.0, HARD_PITY, 1.0, HALF_PITY, 0.5);

    private RecruitmentLuck() {
    }

    /**
     * @param halfPity 100번째 모집의 50% 결과 (100번째에 닿은 적이 없으면 null)
     */
    public record Stack(String kind, String label, int pickups, int current, LuckScore luck, FiftyFifty halfPity) {
    }

    /**
     * @param pickupRate 계산에 쓴 픽업 학생 확률 (모집 1회)
     * @param overall    두 스택을 합친 운 (기록이 없으면 null)
     */
    public record Result(double pickupRate, int halfPity, int hardPity, List<Stack> stacks, LuckScore overall) {
    }

    public static Result calculate(RecruitmentLuckRequest request) {
        if (request == null || request.stacks() == null || request.stacks().isEmpty() || request.stacks().size() > 2) {
            throw invalid("모집 스택 기록이 올바르지 않아요.");
        }
        Set<String> kinds = new HashSet<>();
        List<Stack> stacks = new ArrayList<>();
        for (RecruitmentLuckRequest.StackInput input : request.stacks()) {
            if (input == null || !kinds.add(String.valueOf(input.kind()))) {
                throw invalid("모집 스택 기록이 올바르지 않아요.");
            }
            stacks.add(stack(input));
        }
        LuckScore overall = AnalysisService.combine(stacks.stream().map(Stack::luck).toList());
        return new Result(PICKUP_RATE, HALF_PITY, HARD_PITY, List.copyOf(stacks), overall);
    }

    private static Stack stack(RecruitmentLuckRequest.StackInput input) {
        String label = switch (String.valueOf(input.kind())) {
            case "NORMAL" -> "일반 모집 스택";
            // 공지 이름은 "특별 스택": 한정(특별) 픽업 모집과 페스 모집이 같이 쓴다
            case "SPECIAL" -> "한정 픽업";
            default -> throw invalid("모집 스택 종류가 올바르지 않아요.");
        };
        List<Integer> pickups = input.pickups() == null ? List.of() : input.pickups();
        if (pickups.size() > MAX_PICKUPS) {
            throw invalid("%s 기록은 %d개까지 넣을 수 있어요.".formatted(label, MAX_PICKUPS));
        }
        int current = input.current() == null ? 0 : input.current();
        if (current < 0 || current >= HARD_PITY) {
            throw invalid("지금 스택은 0~%d 사이로 넣어 주세요.".formatted(HARD_PITY - 1));
        }
        int completed = 0;
        int won = 0;
        int played = current >= HALF_PITY ? 1 : 0;
        for (Integer pickup : pickups) {
            if (pickup == null || pickup < 1 || pickup > HARD_PITY) {
                throw invalid("픽업이 나온 스택은 1~%d 사이로 넣어 주세요.".formatted(HARD_PITY));
            }
            completed += pickup;
            if (pickup >= HALF_PITY) {
                played++;
                if (pickup == HALF_PITY) {
                    won++;
                }
            }
        }
        LuckScore luck = PityAnalyzer.luckOf(MODEL, pickups.size(), completed, completed + current);
        FiftyFifty halfPity = played == 0 ? null
                : new FiftyFifty(played, won, 0.5, PityAnalyzer.displayPercent(LuckCalculator.coinTopPercent(played, won, 0.5)));
        return new Stack(input.kind(), label, pickups.size(), current, luck, halfPity);
    }

    private static UserFacingException invalid(String message) {
        return new UserFacingException(HttpStatus.BAD_REQUEST, message);
    }
}
