package io.github.mb8019.warpluck.news;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import io.github.mb8019.warpluck.bluearchive.BlueArchiveCouponService;
import io.github.mb8019.warpluck.broadcast.Broadcast;
import io.github.mb8019.warpluck.broadcast.BroadcastList;
import io.github.mb8019.warpluck.broadcast.BroadcastProperties;
import io.github.mb8019.warpluck.broadcast.BroadcastService;
import io.github.mb8019.warpluck.codes.RedeemCodeService;
import io.github.mb8019.warpluck.codes.RedeemCodes;
import io.github.mb8019.warpluck.eternalreturn.EternalReturnCouponService;
import io.github.mb8019.warpluck.game.Game;
import io.github.mb8019.warpluck.limbus.LimbusRewardList;
import io.github.mb8019.warpluck.limbus.LimbusRewardService;
import io.github.mb8019.warpluck.silverpalace.SilverPalaceCodeService;
import io.github.mb8019.warpluck.silverpalace.SilverPalaceRewardList;
import io.github.mb8019.warpluck.silverpalace.SilverPalaceRewardService;
import io.github.mb8019.warpluck.trickcal.TrickcalCouponService;

/**
 * "새 소식" 꼬리표에 쓰는 번호 모음. 화면과 같이 받아 둔 목록만 읽는다 (오래됐으면 화면처럼 뒤에서 다시 받는다):
 * 방문자가 늘어도 바깥 사이트에 더 묻지 않는다.
 */
@Service
public class NewsService {

    /** 시작하고 이 시간이 지난 방송은 지난 방송으로 본다 (사이트 특별방송 화면과 같다) */
    static final Duration LIVE = Duration.ofHours(2);

    private final RedeemCodeService redeemCodes;
    private final BlueArchiveCouponService blueArchive;
    private final EternalReturnCouponService eternalReturn;
    private final SilverPalaceCodeService silverPalace;
    private final TrickcalCouponService trickcal;
    private final BroadcastService broadcasts;
    private final BroadcastProperties broadcastProperties;
    private final LimbusRewardService limbusRewards;
    private final SilverPalaceRewardService silverPalaceRewards;
    private final Clock clock;

    @Autowired
    public NewsService(RedeemCodeService redeemCodes, BlueArchiveCouponService blueArchive, EternalReturnCouponService eternalReturn,
            SilverPalaceCodeService silverPalace, TrickcalCouponService trickcal, BroadcastService broadcasts, BroadcastProperties broadcastProperties, LimbusRewardService limbusRewards,
            SilverPalaceRewardService silverPalaceRewards) {
        this(redeemCodes, blueArchive, eternalReturn, silverPalace, trickcal, broadcasts, broadcastProperties, limbusRewards, silverPalaceRewards, Clock.systemUTC());
    }

    NewsService(RedeemCodeService redeemCodes, BlueArchiveCouponService blueArchive, EternalReturnCouponService eternalReturn,
            SilverPalaceCodeService silverPalace, TrickcalCouponService trickcal, BroadcastService broadcasts, BroadcastProperties broadcastProperties, LimbusRewardService limbusRewards,
            SilverPalaceRewardService silverPalaceRewards, Clock clock) {
        this.redeemCodes = redeemCodes;
        this.blueArchive = blueArchive;
        this.eternalReturn = eternalReturn;
        this.silverPalace = silverPalace;
        this.trickcal = trickcal;
        this.broadcasts = broadcasts;
        this.broadcastProperties = broadcastProperties;
        this.limbusRewards = limbusRewards;
        this.silverPalaceRewards = silverPalaceRewards;
        this.clock = clock;
    }

    public NewsSummary summary() {
        Instant now = clock.instant();
        Map<String, NewsSummary.Game> games = new LinkedHashMap<>();
        for (Game game : Game.values()) {
            games.put(game.slug(), new NewsSummary.Game(codes(redeemCodes.codesForPage(game)), broadcasts(game.slug(), now), null));
        }
        games.put("bluearchive", new NewsSummary.Game(codes(blueArchive.codesForPage()), broadcasts("bluearchive", now), null));
        games.put("eternalreturn", new NewsSummary.Game(codes(eternalReturn.codesForPage()), broadcasts("eternalreturn", now), null));
        games.put("silverpalace", new NewsSummary.Game(silverPalace(), broadcasts("silverpalace", now), null));
        games.put("maplestory", new NewsSummary.Game(null, broadcasts("maplestory", now), null));
        games.put("lostark", new NewsSummary.Game(null, broadcasts("lostark", now), null));
        games.put("trickcal", new NewsSummary.Game(codes(trickcal.codes()), null, null));
        games.put("limbus", new NewsSummary.Game(null, null, rewards(limbusRewards.rewards())));
        return new NewsSummary(games);
    }

    /** 실버 팰리스는 리딤코드 화면에 보상 소식(공식 유튜브 게시물)도 같이 보여서, 그 글의 번호도 코드 쪽에 넣는다 */
    private List<String> silverPalace() {
        List<String> codes = codes(silverPalace.codesForPage());
        SilverPalaceRewardList rewards = silverPalaceRewards.rewards();
        if (rewards == null || rewards.checkedAt() == null) {
            // 켜 두었는데 아직 못 받았으면 모르는 것으로 (코드만 본 것으로 적으면, 곧 받은 지난 글이 모두 새 소식이 된다)
            return silverPalaceRewards.enabled() ? null : codes;
        }
        return Stream.concat(codes == null ? Stream.empty() : codes.stream(), rewards.rewards().stream().map(SilverPalaceRewardList.Reward::id))
                .distinct().toList();
    }

    /** 받은 적 없는 목록은 null */
    private static List<String> codes(RedeemCodes list) {
        if (list == null || !list.supported() || list.checkedAt() == null) {
            return null;
        }
        return list.codes().stream().map(RedeemCodes.Code::code).distinct().toList();
    }

    /** 끝나지 않은 방송 (시각을 모르는 방송도 넣는다). 받은 적 없거나 꺼져 있으면 null */
    private List<String> broadcasts(String game, Instant now) {
        if (!broadcastProperties.enabled() || !BroadcastService.GAMES.contains(game)) {
            return null;
        }
        BroadcastList list = broadcasts.list(game);
        if (list == null || list.checkedAt() == null) {
            return null;
        }
        return list.broadcasts().stream()
                .filter(broadcast -> broadcast.startsAt() == null || now.isBefore(broadcast.startsAt().plus(LIVE)))
                .map(Broadcast::id)
                .distinct()
                .toList();
    }

    private static List<String> rewards(LimbusRewardList list) {
        if (list == null || list.checkedAt() == null) {
            return null;
        }
        return list.rewards().stream().map(LimbusRewardList.Reward::id).distinct().toList();
    }
}
