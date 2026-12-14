package io.github.mb8019.warpluck.silverpalace;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.springframework.http.HttpStatus;

import io.github.mb8019.warpluck.analysis.AnalysisService;
import io.github.mb8019.warpluck.analysis.LuckScore;
import io.github.mb8019.warpluck.analysis.PityAnalyzer;
import io.github.mb8019.warpluck.config.UserFacingException;

/**
 * 실버 팰리스 개막 운: 뽑기 기록을 받아 올 길이 없어서 방문자가 직접 적은 횟수로 계산한다 (블루 아카이브의 모집 운과 같은 방식).
 * 배너 묶음마다 "그 카운트가 세는 5성이 몇 번째에 나왔는지"와 지금 쌓인 횟수를 받아, 같은 만큼 뽑은 사람들 사이에서 상위 몇 %인지 낸다.
 * 종합은 다른 게임의 배너 종합과 같은 방법으로 합친다. 확률 모델은 {@link SilverPalaceGacha}
 */
public final class SilverPalaceLuck {

    /** 배너 묶음마다 받을 수 있는 기록 수 (계산량을 묶는다) */
    static final int MAX_PICKUPS = 100;

    private SilverPalaceLuck() {
    }

    /**
     * @param target       이 카운트가 세는 것 ("한정 5성 캐릭터")
     * @param baseRate     기본 확률 (공지)
     * @param officialRate 종합 확률 (공지)
     * @param rampStart    확률이 오르기 시작한다고 본 순번 (어림)
     * @param luck         이 묶음의 운 (적은 것이 없으면 null)
     */
    public record Stack(String kind, String label, String target, boolean weapon, int hardPity, double baseRate, double officialRate, int rampStart,
            int pickups, int current, LuckScore luck) {
    }

    /** @param overall 묶음들을 합친 운 (적은 것이 없으면 null) */
    public record Result(List<Stack> stacks, LuckScore overall) {
    }

    public static Result calculate(SilverPalaceLuckRequest request) {
        if (request == null || request.stacks() == null || request.stacks().isEmpty() || request.stacks().size() > SilverPalaceGacha.BANNERS.size()) {
            throw invalid("개막 기록이 올바르지 않아요.");
        }
        Set<String> kinds = new HashSet<>();
        List<Stack> stacks = new ArrayList<>();
        for (SilverPalaceLuckRequest.StackInput input : request.stacks()) {
            if (input == null || !kinds.add(String.valueOf(input.kind()))) {
                throw invalid("개막 기록이 올바르지 않아요.");
            }
            stacks.add(stack(input));
        }
        // 응답은 늘 화면 순서대로 (보낸 순서와 상관없이)
        List<Stack> ordered = SilverPalaceGacha.BANNERS.stream()
                .flatMap(banner -> stacks.stream().filter(stack -> stack.kind().equals(banner.kind()))).toList();
        LuckScore overall = AnalysisService.combine(ordered.stream().map(Stack::luck).toList());
        return new Result(ordered, overall);
    }

    private static Stack stack(SilverPalaceLuckRequest.StackInput input) {
        SilverPalaceGacha.Banner banner = SilverPalaceGacha.banner(String.valueOf(input.kind()))
                .orElseThrow(() -> invalid("개막 종류가 올바르지 않아요."));
        int hard = banner.hardPity();
        List<Integer> pickups = input.pickups() == null ? List.of() : input.pickups();
        if (pickups.size() > MAX_PICKUPS) {
            throw invalid("%s 기록은 %d개까지 넣을 수 있어요.".formatted(banner.label(), MAX_PICKUPS));
        }
        int current = input.current() == null ? 0 : input.current();
        if (current < 0 || current >= hard) {
            throw invalid("%s의 지금 횟수는 0~%d 사이로 넣어 주세요.".formatted(banner.label(), hard - 1));
        }
        int completed = 0;
        for (Integer pickup : pickups) {
            if (pickup == null || pickup < 1 || pickup > hard) {
                throw invalid("%s에서 나온 횟수는 1~%d 사이로 넣어 주세요.".formatted(banner.label(), hard));
            }
            completed += pickup;
        }
        LuckScore luck = PityAnalyzer.luckOf(banner.model(), pickups.size(), completed, completed + current);
        return new Stack(banner.kind(), banner.label(), banner.target(), banner.weapon(), hard, banner.model().baseRate(), banner.officialRate(),
                banner.model().softPityStart(), pickups.size(), current, luck);
    }

    private static UserFacingException invalid(String message) {
        return new UserFacingException(HttpStatus.BAD_REQUEST, message);
    }
}
