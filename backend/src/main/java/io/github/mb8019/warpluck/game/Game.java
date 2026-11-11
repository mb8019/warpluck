package io.github.mb8019.warpluck.game;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import io.github.mb8019.warpluck.luck.BannerModel;

/**
 * 지원하는 게임과 게임별 배너 구성.
 *
 * <p>확률 모델의 기본 확률·천장·픽업 확률은 게임 공지 기준이고, 소프트 천장 구간은 커뮤니티 추정치다.
 * 각 모델의 평균 획득 횟수가 공지된 종합 확률과 맞는지는 테스트로 확인한다 (명조는 소프트 천장 없이 계산해서 예외).
 */
public enum Game {

    GENSHIN("genshin", "원신", "기원", "5성", "hk4e", "gacha_type", 5,
            "https://public-operation-hk4e-sg.hoyoverse.com/gacha_info/api/getGachaLog",
            "https://public-operation-hk4e.mihoyo.com/gacha_info/api/getGachaLog", List.of(
            new BannerType("CHARACTER_EVENT", "캐릭터 이벤트 기원", "301", Set.of("301", "400"), Models.GENSHIN_CHARACTER, ItemKind.CHARACTER, true, true),
            new BannerType("WEAPON_EVENT", "무기 이벤트 기원", "302", Set.of("302"), Models.GENSHIN_WEAPON, ItemKind.EQUIPMENT, true, true),
            new BannerType("STANDARD", "상시 기원", "200", Set.of("200"), Models.GENSHIN_STANDARD, ItemKind.CHARACTER, false, true),
            // 묶음 기원(4.5~)과 Lightrace 기원(6.7~)은 천장을 같이 쓴다. 기록 API는 둘 다 gacha_type 500으로 주고
            // Lightrace 기원은 op_gacha_type 5001을 덧붙인다. 그 값을 gacha_type으로 내보내는 도구도 있을 수 있어서 같이 받는다.
            // 둘 다 고른 5성이 50%로 나오는 구조인데, 무엇을 골랐는지 기록에 없어서 픽업 판정은 하지 않는다
            new BannerType("CHRONICLED", "묶음 기원", "500", Set.of("500", "5001"), Models.GENSHIN_STANDARD, ItemKind.CHARACTER, false, true),
            new BannerType("BEGINNER", "초보자 기원", "100", Set.of("100"), Models.GENSHIN_BEGINNER, ItemKind.CHARACTER, false, false))),

    STAR_RAIL("starrail", "붕괴: 스타레일", "워프", "5성", "hkrpg", "gacha_type", 5,
            "https://public-operation-hkrpg-sg.hoyoverse.com/common/gacha_record/api/getGachaLog",
            "https://public-operation-hkrpg.mihoyo.com/common/gacha_record/api/getGachaLog", List.of(
            new BannerType("CHARACTER_EVENT", "캐릭터 이벤트 워프", "11", Set.of("11"), Models.HSR_CHARACTER, ItemKind.CHARACTER, true, true),
            new BannerType("LIGHT_CONE_EVENT", "광추 이벤트 워프", "12", Set.of("12"), Models.HSR_LIGHT_CONE, ItemKind.EQUIPMENT, true, true),
            // 콜라보 워프(3.4~): 이벤트 워프와 천장을 따로 세고, 콜라보 워프끼리 이어진다. 픽뚫이면 상시 5성이 나온다
            new BannerType("COLLAB_CHARACTER", "캐릭터 콜라보 워프", "21", Set.of("21"), Models.HSR_CHARACTER, ItemKind.CHARACTER, true, true),
            new BannerType("COLLAB_LIGHT_CONE", "광추 콜라보 워프", "22", Set.of("22"), Models.HSR_LIGHT_CONE, ItemKind.EQUIPMENT, true, true),
            new BannerType("STANDARD", "상시 워프", "1", Set.of("1"), Models.HSR_STANDARD, ItemKind.CHARACTER, false, true),
            new BannerType("DEPARTURE", "초행길 워프", "2", Set.of("2"), Models.HSR_DEPARTURE, ItemKind.CHARACTER, false, false))),

    ZZZ("zzz", "젠레스 존 제로", "변조", "S급", "nap", "real_gacha_type", 4,
            "https://public-operation-nap-sg.hoyoverse.com/common/gacha_record/api/getGachaLog",
            "https://public-operation-nap.mihoyo.com/common/gacha_record/api/getGachaLog", List.of(
            new BannerType("AGENT_EVENT", "독점 채널", "2", Set.of("2"), Models.ZZZ_AGENT, ItemKind.CHARACTER, true, true),
            new BannerType("W_ENGINE_EVENT", "W-엔진 채널", "3", Set.of("3"), Models.ZZZ_W_ENGINE, ItemKind.EQUIPMENT, true, true),
            // 재개봉 채널(2.5~): 지난 한정 S급 중 하나를 골라서 뽑는다. 천장은 다른 채널과 따로 세고, 기간마다 첫 S급은
            // 고른 것으로 확정된다. 무엇을 골랐는지 기록에 없어서 픽업 판정은 하지 않고 천장 운만 계산한다
            new BannerType("AGENT_RESCREENING", "독점 재개봉", "102", Set.of("102"), Models.ZZZ_AGENT, ItemKind.CHARACTER, false, true),
            new BannerType("W_ENGINE_REVERBERATION", "W-엔진의 메아리", "103", Set.of("103"), Models.ZZZ_W_ENGINE, ItemKind.EQUIPMENT, false, true),
            new BannerType("STANDARD", "일반 채널", "1", Set.of("1"), Models.ZZZ_AGENT, ItemKind.CHARACTER, false, true),
            new BannerType("BANGBOO", "Bangboo 채널", "5", Set.of("5"), Models.ZZZ_BANGBOO, ItemKind.BANGBOO, false, true))),

    // 쿠로 게임즈: 기록 링크(게임 로그의 튜닝 기록 주소)의 값으로 배너 종류(cardPoolType)마다 기록 전체를 POST로 받는다.
    // 기록 API 주소는 설정(warpluck.kuro)에 있다. 배너 이름은 게임 한국어판 기준이고(공명자 이벤트 튜닝은 확인),
    // 나머지는 같은 말투로 지었다
    WUTHERING_WAVES("wuwa", "명조", "튜닝", "5성", "aki-game", "cardPoolType", 5, null, null, List.of(
            new BannerType("CHARACTER_EVENT", "공명자 이벤트 튜닝", "1", Set.of("1"), Models.WUWA_CHARACTER, ItemKind.CHARACTER, true, true),
            // 무기 이벤트는 첫 5성이 무조건 픽업 무기라서 판정할 것이 없다
            new BannerType("WEAPON_EVENT", "무기 이벤트 튜닝", "2", Set.of("2"), Models.WUWA_WEAPON, ItemKind.EQUIPMENT, false, true),
            // 콜라보 튜닝(3.4~, 联动): 이벤트 튜닝과 천장을 따로 세고 콜라보 튜닝끼리 이어진다. 공명자는 픽뚫이면 상시 5성이 나온다
            new BannerType("COLLAB_CHARACTER", "공명자 콜라보 튜닝", "10", Set.of("10"), Models.WUWA_CHARACTER, ItemKind.CHARACTER, true, true),
            new BannerType("COLLAB_WEAPON", "무기 콜라보 튜닝", "11", Set.of("11"), Models.WUWA_WEAPON, ItemKind.EQUIPMENT, false, true),
            // 메아리 튜닝(3.5~, 忆旅): 지난 한정 5성 중 하나를 골라 50/50으로 뽑는다. 천장은 메아리 튜닝끼리 이어진다
            new BannerType("CHARACTER_REVERB", "공명자 메아리 튜닝", "12", Set.of("12"), Models.WUWA_CHARACTER, ItemKind.CHARACTER, true, true),
            new BannerType("WEAPON_REVERB", "무기 메아리 튜닝", "13", Set.of("13"), Models.WUWA_WEAPON, ItemKind.EQUIPMENT, false, true),
            new BannerType("STANDARD", "공명자 상시 튜닝", "3", Set.of("3"), Models.WUWA_STANDARD, ItemKind.CHARACTER, false, true),
            new BannerType("STANDARD_WEAPON", "무기 상시 튜닝", "4", Set.of("4"), Models.WUWA_STANDARD, ItemKind.EQUIPMENT, false, true),
            // 새 항해 튜닝(新旅)과 초보자 튜닝은 정해진 횟수 안에 고른 5성을 주는 배너라 운 계산에서 뺀다
            new BannerType("CHARACTER_NEW_VOYAGE", "공명자 새 항해 튜닝", "8", Set.of("8"), Models.WUWA_STANDARD, ItemKind.CHARACTER, false, false),
            new BannerType("WEAPON_NEW_VOYAGE", "무기 새 항해 튜닝", "9", Set.of("9"), Models.WUWA_STANDARD, ItemKind.EQUIPMENT, false, false),
            new BannerType("BEGINNER", "초보자 튜닝", "5", Set.of("5"), Models.WUWA_BEGINNER, ItemKind.CHARACTER, false, false),
            new BannerType("BEGINNER_CHOICE", "초보자 자유 선택 튜닝", "6", Set.of("6"), Models.WUWA_STANDARD, ItemKind.CHARACTER, false, false),
            new BannerType("GIVEBACK_CHOICE", "감사 자유 선택 튜닝", "7", Set.of("7"), Models.WUWA_STANDARD, ItemKind.CHARACTER, false, false)));

    /** 기록을 주는 회사. 기록 링크 모양과 받는 방법이 다르다 */
    public enum Provider { HOYOVERSE, KURO }

    private final String slug;
    private final String label;
    private final String pullTerm;
    private final String topRarityLabel;
    private final String hostKeyword;
    private final String poolParam;
    private final int topRank;
    private final String globalApi;
    private final String chinaApi;
    private final List<BannerType> banners;

    Game(String slug, String label, String pullTerm, String topRarityLabel, String hostKeyword, String poolParam,
            int topRank, String globalApi, String chinaApi, List<BannerType> banners) {
        this.slug = slug;
        this.label = label;
        this.pullTerm = pullTerm;
        this.topRarityLabel = topRarityLabel;
        this.hostKeyword = hostKeyword;
        this.poolParam = poolParam;
        this.topRank = topRank;
        this.globalApi = globalApi;
        this.chinaApi = chinaApi;
        this.banners = banners;
    }

    public Provider provider() {
        return this == WUTHERING_WAVES ? Provider.KURO : Provider.HOYOVERSE;
    }

    public static Optional<Game> fromSlug(String slug) {
        return Arrays.stream(values()).filter(game -> game.slug.equals(slug)).findFirst();
    }

    /** API 호스트 이름으로 게임을 알아낸다 (예: public-operation-hk4e-sg → 원신, aki-gm-resources.aki-game.net → 명조). 모르는 호스트면 빈 값 */
    public static Optional<Game> fromHost(String host) {
        return Arrays.stream(values()).filter(game -> host.contains(game.hostKeyword)).findFirst();
    }

    /** URL의 game_biz 값(hk4e_global, hkrpg_cn, nap_global …)으로 게임을 알아낸다 */
    public static Optional<Game> fromGameBiz(String gameBiz) {
        return Arrays.stream(values()).filter(game -> gameBiz.startsWith(game.hostKeyword + "_")).findFirst();
    }

    /** 기록 API 주소. 중국 서버(mihoyo.com)와 글로벌 서버(hoyoverse.com)가 다르다 */
    public String apiEndpoint(boolean china) {
        return china ? chinaApi : globalApi;
    }

    /** 게임 내 웹페이지 주소 경로에 들어가는 게임 키워드 (예: /hkrpg/event/…) */
    public String keyword() {
        return hostKeyword;
    }

    /** 기록의 gacha_type이 속한 배너 (지원하지 않는 배너면 빈 값) */
    public Optional<BannerType> bannerOf(String gachaType) {
        return banners.stream().filter(banner -> banner.recordTypes().contains(gachaType)).findFirst();
    }

    /**
     * 기록의 gacha_type을 배너 묶음 값으로 맞춘다. 세부 배너 번호(예: 2001)를 주는 경우 앞자리로 묶는다.
     * 모르는 값은 그대로 두며, 분석할 때 무시된다.
     */
    public String normalizeGachaType(String gachaType) {
        if (bannerOf(gachaType).isPresent()) {
            return gachaType;
        }
        if (gachaType.length() == 4 && bannerOf(gachaType.substring(0, 1)).isPresent()) {
            return gachaType.substring(0, 1);
        }
        return gachaType;
    }

    /** 최고 등급인지 (젠레스 존 제로는 rank_type 4가 S급) */
    public boolean isTop(int rank) {
        return rank == topRank;
    }

    /** 그 아래 등급인지 (4성 / A급) */
    public boolean isSecond(int rank) {
        return rank == topRank - 1;
    }

    public String slug() {
        return slug;
    }

    public String label() {
        return label;
    }

    public String pullTerm() {
        return pullTerm;
    }

    public String topRarityLabel() {
        return topRarityLabel;
    }

    public String poolParam() {
        return poolParam;
    }

    /** 최고 등급의 rank_type 값 (원신·스타레일 5, 젠레스 4) */
    public int topRank() {
        return topRank;
    }

    public List<BannerType> banners() {
        return banners;
    }

    /** enum 생성자에서 static 필드를 참조할 수 없어서 따로 둔다 */
    private static final class Models {
        // 5.0부터 「별빛 포착」으로 픽업이 아닐 때 픽업이 나올 확률이 55% (공식 종합 확률)
        static final BannerModel GENSHIN_CHARACTER = new BannerModel(0.006, 74, 0.06, 90, 0.55);
        static final BannerModel GENSHIN_STANDARD = new BannerModel(0.006, 74, 0.06, 90, 1.0);
        static final BannerModel GENSHIN_WEAPON = new BannerModel(0.007, 63, 0.07, 80, 0.75);
        static final BannerModel GENSHIN_BEGINNER = new BannerModel(0.006, 74, 0.06, 90, 1.0);
        // 공지(3.2 버전 이벤트 워프 「별빛 인연의 초대」): 50%는 확률 UP 캐릭터, 나머지 50%는 이번 워프에서 얻을 수 있는 모든 5성
        // (확률 UP 1명 + 초대 캐릭터 7명) 중 하나가 같은 확률로 나온다. 그래서 확정이 아닐 때 픽업일 확률은 50% + 50%/8 = 56.25%.
        // 캐릭터 콜라보 워프도 같은 규칙이다. 광추는 공지에 75%만 나와 있어서 그대로 둔다
        static final BannerModel HSR_CHARACTER = new BannerModel(0.006, 74, 0.06, 90, 0.5625);
        static final BannerModel HSR_STANDARD = new BannerModel(0.006, 74, 0.06, 90, 1.0);
        static final BannerModel HSR_LIGHT_CONE = BannerModel.LIGHT_CONE;
        static final BannerModel HSR_DEPARTURE = BannerModel.DEPARTURE;
        static final BannerModel ZZZ_AGENT = new BannerModel(0.006, 74, 0.06, 90, 0.5);
        // W-엔진·Bangboo: 기본 1%, 종합 2.0%가 되도록 소프트 천장을 65회부터 +6%로 둔다 (평균 49.9회)
        static final BannerModel ZZZ_W_ENGINE = new BannerModel(0.01, 65, 0.06, 80, 0.75);
        static final BannerModel ZZZ_BANGBOO = new BannerModel(0.01, 65, 0.06, 80, 1.0);
        // 명조: 기본 0.8%, 80회 천장. 소프트 천장은 공식 값이 없어서 두지 않는다 (80회 전까지 0.8%로 같음, 평균 59.3회).
        // 공지된 종합 확률 1.8%(평균 55.6회)보다 평균 간격이 길게 잡혀서, 실제 유저는 조금 운 좋은 쪽으로 나올 수 있다
        static final BannerModel WUWA_CHARACTER = new BannerModel(0.008, 80, 0.0, 80, 0.5);
        static final BannerModel WUWA_WEAPON = new BannerModel(0.008, 80, 0.0, 80, 1.0);
        static final BannerModel WUWA_STANDARD = new BannerModel(0.008, 80, 0.0, 80, 1.0);
        // 초보자 튜닝: 50회 안에 5성 확정
        static final BannerModel WUWA_BEGINNER = new BannerModel(0.008, 50, 0.0, 50, 1.0);
    }
}
