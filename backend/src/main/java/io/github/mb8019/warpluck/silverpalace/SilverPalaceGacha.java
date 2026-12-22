package io.github.mb8019.warpluck.silverpalace;

import java.util.List;
import java.util.Optional;

import io.github.mb8019.warpluck.luck.BannerModel;

/**
 * 실버 팰리스의 개막(뽑기) 확률 구조. 운 분석과 뽑기 계획이 같이 쓴다.
 *
 * <p>공식 「개막 규칙 설명」 공지(2026-12-14 출시 때의 공지 172·174·176·178)에 적힌 것:
 * <ul>
 *   <li>기간 한정 공연: 한정 5성 캐릭터의 기본 확률 0.4%, 최대 100회 안에 확정, 종합 확률 1.4%.
 *       확정 획득 카운트는 모든 기간 한정 공연이 같이 쓰고, 한정 5성 캐릭터가 나오면 0으로 돌아간다</li>
 *   <li>기간 한정 독백: 한정 5성 동기의 기본 확률 0.4%, 최대 80회 안에 확정, 종합 확률 1.5%. 카운트 규칙은 같다</li>
 *   <li>상설 공연·상설 독백: 5성의 기본 확률 0.8%, 최대 80회 안에 확정, 종합 확률 1.8%</li>
 * </ul>
 *
 * <p>확률이 오르는 구간은 공식 공지 「스튜디오 편지」(2026-12-19, 공지 378)에 적힌 대로다: 네 묶음 모두 66번째 개막부터 매회 오르고,
 * 확정 바로 앞 순번에 한정 공연은 30%(99번째), 한정 독백은 14.4%(79번째), 상설은 35.8%(79번째)가 된다. 그다음 순번이 확정이다.
 * 그 사이를 어떻게 오르는지는 "매회 증가"뿐이라 고르게 오른다고 본다 (한정 독백은 한 번에 정확히 1%p, 상설은 2.5%p가 된다).
 * 이렇게 계산한 종합 확률은 한정 독백 1.53%·상설 1.81%로 공지(1.5%·1.8%)와 맞고, 한정 공연은 1.49%로 공지(1.4%)보다 조금 높다:
 * 한정 공연의 구간은 고르게 오르지 않을 수 있다. 화면에도 그렇게 적는다.
 *
 * <p>데뷔 공연(최대 50회, 10회 개막만)은 한 번 채우면 끝나는 배너라 다루지 않는다.
 */
public final class SilverPalaceGacha {

    private SilverPalaceGacha() {
    }

    /**
     * 확정 획득 카운트를 따로 세는 배너 묶음
     *
     * @param kind         요청·응답에서 쓰는 이름
     * @param label        게임 안 이름
     * @param target       이 카운트가 세는 것 ("한정 5성 캐릭터")
     * @param weapon       동기(무기) 배너인지
     * @param limited      기간 한정 배너인지 (뽑기 계획은 이것만 다룬다)
     * @param model        확률 모델
     * @param officialRate 공지의 종합 확률 (0~1)
     */
    public record Banner(String kind, String label, String target, boolean weapon, boolean limited, BannerModel model, double officialRate) {

        public int hardPity() {
            return model.hardPity();
        }
    }

    /** 확률이 오르기 시작하는 순번 (공지: 네 묶음 모두 66번째) */
    public static final int RAMP_START = 66;

    /** 66번째부터 고르게 올라 확정 바로 앞 순번에 공지의 확률(top)이 되고, 확정 순번에 100%가 되는 모델 */
    private static BannerModel ramp(double baseRate, double top, int hardPity) {
        return new BannerModel(baseRate, RAMP_START, (top - baseRate) / (hardPity - RAMP_START), hardPity, 1.0);
    }

    public static final Banner LIMITED_CHARACTER =
            new Banner("LIMITED_CHARACTER", "기간 한정 공연", "한정 5성 캐릭터", false, true, ramp(0.004, 0.30, 100), 0.014);
    public static final Banner LIMITED_WEAPON =
            new Banner("LIMITED_WEAPON", "기간 한정 독백", "한정 5성 동기", true, true, ramp(0.004, 0.144, 80), 0.015);
    public static final Banner STANDARD_CHARACTER =
            new Banner("STANDARD_CHARACTER", "상설 공연", "5성 캐릭터", false, false, ramp(0.008, 0.358, 80), 0.018);
    public static final Banner STANDARD_WEAPON =
            new Banner("STANDARD_WEAPON", "상설 독백", "5성 동기", true, false, ramp(0.008, 0.358, 80), 0.018);

    /** 화면에 보여 주는 순서 */
    public static final List<Banner> BANNERS = List.of(LIMITED_CHARACTER, LIMITED_WEAPON, STANDARD_CHARACTER, STANDARD_WEAPON);

    public static Optional<Banner> banner(String kind) {
        return BANNERS.stream().filter(banner -> banner.kind().equals(kind)).findFirst();
    }
}
