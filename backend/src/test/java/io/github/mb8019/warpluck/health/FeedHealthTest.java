package io.github.mb8019.warpluck.health;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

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

class FeedHealthTest {

    private static final Instant CHECKED = Instant.parse("2026-11-27T05:40:00Z");

    private final RedeemCodeService redeemCodes = mock(RedeemCodeService.class);
    private final RedeemCodeProperties redeemCodeProperties = mock(RedeemCodeProperties.class);
    private final BlueArchiveCouponService blueArchiveCoupons = mock(BlueArchiveCouponService.class);
    private final MollulogFutureService futures = mock(MollulogFutureService.class);
    private final BlueArchiveProperties blueArchiveProperties = mock(BlueArchiveProperties.class);
    private final EternalReturnCouponService eternalReturnCoupons = mock(EternalReturnCouponService.class);
    private final EternalReturnProperties eternalReturnProperties = mock(EternalReturnProperties.class);
    private final BroadcastService broadcasts = mock(BroadcastService.class);
    private final BroadcastProperties broadcastProperties = mock(BroadcastProperties.class);
    private final EndgameService endgame = mock(EndgameService.class);
    private final EndgameProperties endgameProperties = mock(EndgameProperties.class);
    private final LimbusNewsService limbusNews = mock(LimbusNewsService.class);
    private final LimbusProperties limbusProperties = mock(LimbusProperties.class);
    private final SilverPalaceRewardService silverPalaceRewards = mock(SilverPalaceRewardService.class);
    private final SilverPalaceRewardProperties silverPalaceRewardProperties = new SilverPalaceRewardProperties(true, true, null, null);
    private final TrickcalCouponService trickcalCoupons = mock(TrickcalCouponService.class);
    private final TrickcalProperties trickcalProperties = new TrickcalProperties(true, null, null, null, null);
    private final LostArkNewsService lostArkNews = mock(LostArkNewsService.class);
    private final LostArkProperties lostArkProperties = new LostArkProperties(true, null, null, null, null);
    private final LimbusRewardService limbusRewards = mock(LimbusRewardService.class);
    private final LimbusRewardProperties limbusRewardProperties = mock(LimbusRewardProperties.class);
    private final GgstNewsService ggstNews = mock(GgstNewsService.class);
    private final GgstNewsProperties ggstNewsProperties = mock(GgstNewsProperties.class);

    private FeedHealth health() {
        return new FeedHealth(redeemCodes, redeemCodeProperties, blueArchiveCoupons, futures, blueArchiveProperties, eternalReturnCoupons,
                eternalReturnProperties, broadcasts, broadcastProperties, endgame, endgameProperties, limbusNews, limbusProperties, limbusRewards,
                limbusRewardProperties, ggstNews, ggstNewsProperties, silverPalaceRewards, silverPalaceRewardProperties, trickcalCoupons, trickcalProperties, lostArkNews, lostArkProperties);
    }

    private static RedeemCodes codes(String game, Instant checkedAt, boolean stale) {
        return new RedeemCodes(game, true, List.of(), checkedAt, stale);
    }

    @Test
    void listsEveryFeedWithItsStateAndWhetherTheFeatureIsOn() {
        for (Game game : Game.values()) {
            when(redeemCodes.codesForPage(game)).thenReturn(codes(game.slug(), CHECKED, false));
        }
        // 원신 리딤코드는 최근 확인에 실패해서 예전 목록을 보여 주는 중
        when(redeemCodes.codesForPage(Game.GENSHIN)).thenReturn(codes("genshin", CHECKED, true));
        when(redeemCodeProperties.enabled()).thenReturn(true);
        when(blueArchiveCoupons.codesForPage()).thenReturn(codes("bluearchive", CHECKED, false));
        when(futures.scheduleForPage()).thenReturn(new FutureSchedule(List.of(), null, false));
        when(blueArchiveProperties.enabled()).thenReturn(true);
        when(eternalReturnCoupons.codesForPage()).thenReturn(codes("eternalreturn", null, false));
        when(eternalReturnProperties.enabled()).thenReturn(false);
        when(broadcasts.list(anyString())).thenAnswer(call -> new BroadcastList(call.getArgument(0), List.of(), CHECKED, false));
        when(broadcasts.list("wuwa")).thenReturn(new BroadcastList("wuwa", List.of(), null, true));
        when(broadcastProperties.enabled()).thenReturn(true);
        when(endgame.schedule()).thenReturn(new EndgameSchedule("starrail", List.of(), CHECKED, false));
        when(endgameProperties.enabled()).thenReturn(true);
        when(limbusNews.news()).thenReturn(new LimbusNews(List.of(), List.of(), List.of(), null, CHECKED, true));
        when(limbusProperties.enabled()).thenReturn(true);
        when(limbusRewards.rewards()).thenReturn(new LimbusRewardList(List.of(), CHECKED, false));
        when(limbusRewardProperties.enabled()).thenReturn(true);
        when(silverPalaceRewards.rewards()).thenReturn(new SilverPalaceRewardList(List.of(), CHECKED, false));
        when(trickcalCoupons.codes()).thenReturn(codes("trickcal", CHECKED, false));
        when(lostArkNews.news()).thenReturn(new LostArkNews(List.of(), List.of(), List.of(), List.of(), CHECKED, false));
        when(ggstNews.news()).thenReturn(new GgstNews(List.of(), null, false));
        when(ggstNewsProperties.enabled()).thenReturn(false);

        List<FeedStatus.Feed> feeds = health().feeds();

        assertThat(feeds).extracting(FeedStatus.Feed::id).containsExactly("codes-genshin", "codes-starrail", "codes-zzz", "codes-wuwa",
                "codes-bluearchive", "codes-eternalreturn", "codes-trickcal", "broadcasts-genshin", "broadcasts-starrail", "broadcasts-zzz", "broadcasts-wuwa",
                "broadcasts-bluearchive", "broadcasts-eternalreturn", "broadcasts-maplestory", "broadcasts-silverpalace", "broadcasts-lostark", "bluearchive-futures", "starrail-endgame", "limbus-news", "limbus-rewards",
                "silverpalace-rewards", "ggst-news", "lostark-news");
        // 적어 두는 칸이 40자다
        assertThat(feeds).allSatisfy(feed -> assertThat(feed.id().length()).isLessThanOrEqualTo(40));
        assertThat(feeds).extracting(FeedStatus.Feed::id).doesNotHaveDuplicates();
        Map<String, FeedStatus.Feed> byId = feeds.stream().collect(Collectors.toMap(FeedStatus.Feed::id, feed -> feed));
        assertThat(byId.get("codes-genshin").label()).isEqualTo("원신 리딤코드");
        assertThat(byId.get("codes-wuwa").label()).isEqualTo("명조 리딤코드");
        assertThat(byId.get("broadcasts-bluearchive").label()).isEqualTo("블루 아카이브 특별방송");
        assertThat(byId.get("codes-eternalreturn").label()).isEqualTo("이터널 리턴 쿠폰");
        // 못 받는 중: 예전 목록을 보여 주는 것, 켜 두었는데 받은 적이 없는 것
        assertThat(feeds.stream().filter(FeedStatus.Feed::failing).map(FeedStatus.Feed::id))
                .containsExactly("codes-genshin", "broadcasts-wuwa", "bluearchive-futures", "limbus-news");
        // 꺼 둔 기능은 받은 적이 없어도 못 받는 것이 아니다
        assertThat(byId.get("codes-eternalreturn").enabled()).isFalse();
        assertThat(byId.get("ggst-news").failing()).isFalse();
        assertThat(byId.get("codes-starrail")).isEqualTo(new FeedStatus.Feed("codes-starrail", "스타레일 리딤코드", true, CHECKED, false, null));
        assertThat(feeds).allSatisfy(feed -> assertThat(feed.downSince()).isNull());
    }

    @Test
    void aGameWithoutACodeListIsLeftOut() {
        when(redeemCodes.codesForPage(any())).thenAnswer(call -> new RedeemCodes(((Game) call.getArgument(0)).slug(), false, List.of(), null, false));
        when(blueArchiveCoupons.codesForPage()).thenReturn(codes("bluearchive", CHECKED, false));
        when(futures.scheduleForPage()).thenReturn(new FutureSchedule(List.of(), CHECKED, false));
        when(eternalReturnCoupons.codesForPage()).thenReturn(codes("eternalreturn", CHECKED, false));
        when(broadcasts.list(anyString())).thenAnswer(call -> new BroadcastList(call.getArgument(0), List.of(), CHECKED, false));
        when(endgame.schedule()).thenReturn(new EndgameSchedule("starrail", List.of(), CHECKED, false));
        when(limbusNews.news()).thenReturn(new LimbusNews(List.of(), List.of(), List.of(), null, CHECKED, false));
        when(limbusRewards.rewards()).thenReturn(new LimbusRewardList(List.of(), CHECKED, false));
        when(silverPalaceRewards.rewards()).thenReturn(new SilverPalaceRewardList(List.of(), CHECKED, false));
        when(trickcalCoupons.codes()).thenReturn(codes("trickcal", CHECKED, false));
        when(lostArkNews.news()).thenReturn(new LostArkNews(List.of(), List.of(), List.of(), List.of(), CHECKED, false));
        when(ggstNews.news()).thenReturn(new GgstNews(List.of(), CHECKED, false));

        assertThat(health().feeds()).extracting(FeedStatus.Feed::id).noneMatch(id -> id.startsWith("codes-g") || id.equals("codes-zzz"))
                .contains("codes-bluearchive", "ggst-news").hasSize(19);
    }
}
