package io.github.mb8019.warpluck.health;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import io.github.mb8019.warpluck.bluearchive.BlueArchiveCouponService;
import io.github.mb8019.warpluck.bluearchive.BlueArchiveProperties;
import io.github.mb8019.warpluck.bluearchive.FutureSchedule;
import io.github.mb8019.warpluck.bluearchive.MollulogFutureService;
import io.github.mb8019.warpluck.broadcast.BroadcastList;
import io.github.mb8019.warpluck.broadcast.BroadcastProperties;
import io.github.mb8019.warpluck.broadcast.BroadcastService;
import io.github.mb8019.warpluck.codes.RedeemCodeProperties;
import io.github.mb8019.warpluck.codes.RedeemCodeService;
import io.github.mb8019.warpluck.codes.RedeemCodes;
import io.github.mb8019.warpluck.endgame.EndgameProperties;
import io.github.mb8019.warpluck.endgame.EndgameSchedule;
import io.github.mb8019.warpluck.endgame.EndgameService;
import io.github.mb8019.warpluck.eternalreturn.EternalReturnCouponService;
import io.github.mb8019.warpluck.eternalreturn.EternalReturnProperties;
import io.github.mb8019.warpluck.game.Game;
import io.github.mb8019.warpluck.ggst.GgstNews;
import io.github.mb8019.warpluck.ggst.GgstNewsProperties;
import io.github.mb8019.warpluck.ggst.GgstNewsService;
import io.github.mb8019.warpluck.limbus.LimbusNews;
import io.github.mb8019.warpluck.limbus.LimbusNewsService;
import io.github.mb8019.warpluck.limbus.LimbusProperties;
import io.github.mb8019.warpluck.limbus.LimbusRewardList;
import io.github.mb8019.warpluck.limbus.LimbusRewardProperties;
import io.github.mb8019.warpluck.limbus.LimbusRewardService;
import io.github.mb8019.warpluck.lostark.LostArkNews;
import io.github.mb8019.warpluck.lostark.LostArkNewsService;
import io.github.mb8019.warpluck.lostark.LostArkProperties;
import io.github.mb8019.warpluck.silverpalace.SilverPalaceRewardList;
import io.github.mb8019.warpluck.silverpalace.SilverPalaceRewardProperties;
import io.github.mb8019.warpluck.silverpalace.SilverPalaceRewardService;
import io.github.mb8019.warpluck.trickcal.TrickcalCouponService;
import io.github.mb8019.warpluck.trickcal.TrickcalProperties;

/**
 * 서버가 받아 두는 목록들을 한 번에 훑어 지금 상태를 모은다. 화면이 쓰는 것과 같은 "받아 둔 것"을 읽는다
 * (오래됐으면 화면처럼 뒤에서 다시 받는다): 여기서 바깥 사이트를 기다리지 않는다.
 * 못 받기 시작한 때(downSince)는 여기서 모른다: FeedWatcher가 DB에 적어 둔 값으로 채운다
 */
@Component
public class FeedHealth {

    private static final Map<String, String> GAMES = Map.of(
            "genshin", "원신",
            "starrail", "스타레일",
            "zzz", "젠레스",
            "wuwa", "명조",
            "bluearchive", "블루 아카이브",
            "eternalreturn", "이터널 리턴",
            "maplestory", "메이플스토리",
            "silverpalace", "실버 팰리스",
            "lostark", "로스트아크");

    private final RedeemCodeService redeemCodes;
    private final RedeemCodeProperties redeemCodeProperties;
    private final BlueArchiveCouponService blueArchiveCoupons;
    private final MollulogFutureService futures;
    private final BlueArchiveProperties blueArchiveProperties;
    private final EternalReturnCouponService eternalReturnCoupons;
    private final EternalReturnProperties eternalReturnProperties;
    private final BroadcastService broadcasts;
    private final BroadcastProperties broadcastProperties;
    private final EndgameService endgame;
    private final EndgameProperties endgameProperties;
    private final LimbusNewsService limbusNews;
    private final LimbusProperties limbusProperties;
    private final LimbusRewardService limbusRewards;
    private final LimbusRewardProperties limbusRewardProperties;
    private final GgstNewsService ggstNews;
    private final GgstNewsProperties ggstNewsProperties;
    private final SilverPalaceRewardService silverPalaceRewards;
    private final SilverPalaceRewardProperties silverPalaceRewardProperties;
    private final TrickcalCouponService trickcalCoupons;
    private final TrickcalProperties trickcalProperties;
    private final LostArkNewsService lostArkNews;
    private final LostArkProperties lostArkProperties;

    public FeedHealth(RedeemCodeService redeemCodes, RedeemCodeProperties redeemCodeProperties, BlueArchiveCouponService blueArchiveCoupons,
            MollulogFutureService futures, BlueArchiveProperties blueArchiveProperties, EternalReturnCouponService eternalReturnCoupons,
            EternalReturnProperties eternalReturnProperties, BroadcastService broadcasts, BroadcastProperties broadcastProperties,
            EndgameService endgame, EndgameProperties endgameProperties, LimbusNewsService limbusNews, LimbusProperties limbusProperties,
            LimbusRewardService limbusRewards, LimbusRewardProperties limbusRewardProperties, GgstNewsService ggstNews,
            GgstNewsProperties ggstNewsProperties, SilverPalaceRewardService silverPalaceRewards,
            SilverPalaceRewardProperties silverPalaceRewardProperties, TrickcalCouponService trickcalCoupons, TrickcalProperties trickcalProperties,
            LostArkNewsService lostArkNews, LostArkProperties lostArkProperties) {
        this.redeemCodes = redeemCodes;
        this.redeemCodeProperties = redeemCodeProperties;
        this.blueArchiveCoupons = blueArchiveCoupons;
        this.futures = futures;
        this.blueArchiveProperties = blueArchiveProperties;
        this.eternalReturnCoupons = eternalReturnCoupons;
        this.eternalReturnProperties = eternalReturnProperties;
        this.broadcasts = broadcasts;
        this.broadcastProperties = broadcastProperties;
        this.endgame = endgame;
        this.endgameProperties = endgameProperties;
        this.limbusNews = limbusNews;
        this.limbusProperties = limbusProperties;
        this.limbusRewards = limbusRewards;
        this.limbusRewardProperties = limbusRewardProperties;
        this.ggstNews = ggstNews;
        this.ggstNewsProperties = ggstNewsProperties;
        this.silverPalaceRewards = silverPalaceRewards;
        this.silverPalaceRewardProperties = silverPalaceRewardProperties;
        this.trickcalCoupons = trickcalCoupons;
        this.trickcalProperties = trickcalProperties;
        this.lostArkNews = lostArkNews;
        this.lostArkProperties = lostArkProperties;
    }

    /** 모든 목록의 지금 상태 (downSince는 비어 있다) */
    public List<FeedStatus.Feed> feeds() {
        List<FeedStatus.Feed> out = new ArrayList<>();
        for (Game game : Game.values()) {
            RedeemCodes codes = redeemCodes.codesForPage(game);
            if (codes != null && codes.supported()) {
                out.add(feed("codes-" + game.slug(), name(game.slug()) + " 리딤코드", redeemCodeProperties.enabled(), codes.checkedAt(), codes.stale()));
            }
        }
        RedeemCodes blueArchive = blueArchiveCoupons.codesForPage();
        out.add(feed("codes-bluearchive", "블루 아카이브 쿠폰", blueArchiveProperties.enabled(), blueArchive.checkedAt(), blueArchive.stale()));
        RedeemCodes eternalReturn = eternalReturnCoupons.codesForPage();
        out.add(feed("codes-eternalreturn", "이터널 리턴 쿠폰", eternalReturnProperties.enabled(), eternalReturn.checkedAt(), eternalReturn.stale()));
        RedeemCodes trickcal = trickcalCoupons.codes();
        out.add(feed("codes-trickcal", "트릭컬 쿠폰", trickcalProperties.enabled(), trickcal.checkedAt(), trickcal.stale()));
        for (String game : BroadcastService.GAMES) {
            BroadcastList list = broadcasts.list(game);
            out.add(feed("broadcasts-" + game, name(game) + " 특별방송", broadcastProperties.enabled(), list.checkedAt(), list.stale()));
        }
        FutureSchedule schedule = futures.scheduleForPage();
        out.add(feed("bluearchive-futures", "블루 아카이브 미래시", blueArchiveProperties.enabled(), schedule.checkedAt(), schedule.stale()));
        EndgameSchedule seasons = endgame.schedule();
        out.add(feed("starrail-endgame", "스타레일 고난이도 일정", endgameProperties.enabled(), seasons.checkedAt(), seasons.stale()));
        LimbusNews news = limbusNews.news();
        out.add(feed("limbus-news", "림버스 컴퍼니 소식", limbusProperties.enabled(), news.checkedAt(), news.stale()));
        LimbusRewardList rewards = limbusRewards.rewards();
        out.add(feed("limbus-rewards", "림버스 컴퍼니 우편 보상", limbusRewardProperties.enabled(), rewards.checkedAt(), rewards.stale()));
        SilverPalaceRewardList posts = silverPalaceRewards.rewards();
        out.add(feed("silverpalace-rewards", "실버 팰리스 보상 소식", silverPalaceRewardProperties.enabled(), posts.checkedAt(), posts.stale()));
        GgstNews ggst = ggstNews.news();
        out.add(feed("ggst-news", "길티기어 새소식", ggstNewsProperties.enabled(), ggst.checkedAt(), ggst.stale()));
        LostArkNews lostArk = lostArkNews.news();
        out.add(feed("lostark-news", "로스트아크 소식", lostArkProperties.enabled(), lostArk.checkedAt(), lostArk.stale()));
        return List.copyOf(out);
    }

    private static FeedStatus.Feed feed(String id, String label, boolean enabled, Instant checkedAt, boolean stale) {
        return new FeedStatus.Feed(id, label, enabled, checkedAt, stale, null);
    }

    private static String name(String game) {
        return GAMES.getOrDefault(game, game);
    }
}
