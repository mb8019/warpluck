package io.github.mb8019.warpluck.news;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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
    private final BroadcastService broadcasts;
    private final BroadcastProperties broadcastProperties;
    private final LimbusRewardService limbusRewards;
    private final Clock clock;

    @Autowired
    public NewsService(RedeemCodeService redeemCodes, BlueArchiveCouponService blueArchive, EternalReturnCouponService eternalReturn,
            SilverPalaceCodeService silverPalace, BroadcastService broadcasts, BroadcastProperties broadcastProperties, LimbusRewardService limbusRewards) {
        this(redeemCodes, blueArchive, eternalReturn, silverPalace, broadcasts, broadcastProperties, limbusRewards, Clock.systemUTC());
    }

    NewsService(RedeemCodeService redeemCodes, BlueArchiveCouponService blueArchive, EternalReturnCouponService eternalReturn,
            SilverPalaceCodeService silverPalace, BroadcastService broadcasts, BroadcastProperties broadcastProperties, LimbusRewardService limbusRewards, Clock clock) {
        this.redeemCodes = redeemCodes;
        this.blueArchive = blueArchive;
        this.eternalReturn = eternalReturn;
        this.silverPalace = silverPalace;
        this.broadcasts = broadcasts;
        this.broadcastProperties = broadcastProperties;
        this.limbusRewards = limbusRewards;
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
        games.put("silverpalace", new NewsSummary.Game(codes(silverPalace.codesForPage()), broadcasts("silverpalace", now), null));
        games.put("maplestory", new NewsSummary.Game(null, broadcasts("maplestory", now), null));
        games.put("limbus", new NewsSummary.Game(null, null, rewards(limbusRewards.rewards())));
        return new NewsSummary(games);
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
