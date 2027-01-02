package io.github.mb8019.warpluck.news;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.github.mb8019.warpluck.bluearchive.BlueArchiveCouponService;
import io.github.mb8019.warpluck.broadcast.Broadcast;
import io.github.mb8019.warpluck.broadcast.BroadcastList;
import io.github.mb8019.warpluck.broadcast.BroadcastProperties;
import io.github.mb8019.warpluck.broadcast.BroadcastService;
import io.github.mb8019.warpluck.codes.RedeemCodeService;
import io.github.mb8019.warpluck.codes.RedeemCodes;
import io.github.mb8019.warpluck.eternalreturn.EternalReturnCouponService;
import io.github.mb8019.warpluck.silverpalace.SilverPalaceCodeService;
import io.github.mb8019.warpluck.trickcal.TrickcalCouponService;
import io.github.mb8019.warpluck.game.Game;
import io.github.mb8019.warpluck.limbus.LimbusRewardList;
import io.github.mb8019.warpluck.limbus.LimbusRewardService;
import io.github.mb8019.warpluck.silverpalace.SilverPalaceRewardList;
import io.github.mb8019.warpluck.silverpalace.SilverPalaceRewardService;

class NewsServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-23T08:00:00Z");
    private static final Instant CHECKED = Instant.parse("2026-11-23T07:55:00Z");

    private final RedeemCodeService redeemCodes = mock(RedeemCodeService.class);
    private final BlueArchiveCouponService blueArchive = mock(BlueArchiveCouponService.class);
    private final EternalReturnCouponService eternalReturn = mock(EternalReturnCouponService.class);
    private final SilverPalaceCodeService silverPalace = mock(SilverPalaceCodeService.class);
    private final TrickcalCouponService trickcal = mock(TrickcalCouponService.class);
    private final BroadcastService broadcasts = mock(BroadcastService.class);
    private final BroadcastProperties broadcastProperties = mock(BroadcastProperties.class);
    private final SilverPalaceRewardService silverPalaceRewards = mock(SilverPalaceRewardService.class);
    private final LimbusRewardService limbus = mock(LimbusRewardService.class);

    private static RedeemCodes codes(String game, Instant checked, String... codes) {
        return new RedeemCodes(game, true, java.util.Arrays.stream(codes).map(code -> new RedeemCodes.Code(code, List.of(), null, null, null)).toList(),
                checked, false);
    }

    private static Broadcast broadcast(String id, Instant startsAt) {
        return new Broadcast(id, "genshin", null, id, startsAt, null, null, null);
    }

    @BeforeEach
    void setUp() {
        for (Game game : Game.values()) {
            when(redeemCodes.codesForPage(game)).thenReturn(codes(game.slug(), CHECKED));
        }
        when(redeemCodes.codesForPage(Game.GENSHIN)).thenReturn(codes("genshin", CHECKED, "GENSHINGIFT", "SPRINGCODE"));
        // 스타레일은 아직 받지 못했다
        when(redeemCodes.codesForPage(Game.STAR_RAIL)).thenReturn(codes("starrail", null));
        when(blueArchive.codesForPage()).thenReturn(codes("bluearchive", CHECKED, "5YEARSWITHSENSEI"));
        when(eternalReturn.codesForPage()).thenReturn(codes("eternalreturn", CHECKED, "S13GLORYSTART", "KGA26ESPORTS"));
        when(silverPalace.codesForPage()).thenReturn(codes("silverpalace", CHECKED, "SILVERPALACE1214"));
        when(trickcal.codes()).thenReturn(codes("trickcal", CHECKED, "NEWYEARGIFT"));
        when(broadcastProperties.enabled()).thenReturn(true);
        when(broadcasts.list(any())).thenAnswer(invocation -> new BroadcastList(invocation.getArgument(0), List.of(), CHECKED, false));
        when(broadcasts.list("genshin")).thenReturn(new BroadcastList("genshin", List.of(
                broadcast("genshin-7.3", Instant.parse("2026-11-27T11:00:00Z")),
                // 1시간 전 시작: 아직 방송 중
                broadcast("genshin-live", Instant.parse("2026-11-23T07:00:00Z")),
                // 시각을 모르는 방송 (연기 등)
                broadcast("genshin-unknown", null),
                // 끝난 방송은 뺀다
                broadcast("genshin-7.2", Instant.parse("2026-10-24T11:00:00Z"))), CHECKED, false));
        when(broadcasts.list("eternalreturn")).thenReturn(new BroadcastList("eternalreturn", List.of(), null, true));
        when(limbus.rewards()).thenReturn(new LimbusRewardList(List.of(
                new LimbusRewardList.Reward("690899935132911478#0", "10주년", "광기", null, null, Instant.parse("2026-12-17T01:00:00Z"), "공지", null)),
                CHECKED, false));
    }

    private NewsService service() {
        return new NewsService(redeemCodes, blueArchive, eternalReturn, silverPalace, trickcal, broadcasts, broadcastProperties, limbus, silverPalaceRewards, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void summarisesWhatEachGameShowsNow() {
        NewsSummary summary = service().summary();
        assertThat(summary.games()).containsOnlyKeys("genshin", "starrail", "zzz", "wuwa", "bluearchive", "eternalreturn", "silverpalace", "maplestory", "trickcal", "lostark", "limbus");
        assertThat(summary.games().get("trickcal").codes()).containsExactly("NEWYEARGIFT");
        assertThat(summary.games().get("trickcal").broadcasts()).isNull();
        // 메이플스토리는 리딤코드가 없고 특별방송만 있다
        assertThat(summary.games().get("maplestory").codes()).isNull();
        NewsSummary.Game genshin = summary.games().get("genshin");
        assertThat(genshin.codes()).containsExactly("GENSHINGIFT", "SPRINGCODE");
        assertThat(genshin.broadcasts()).containsExactly("genshin-7.3", "genshin-live", "genshin-unknown");
        assertThat(genshin.rewards()).isNull();
        // 받지 못한 목록은 null (빈 목록과 다르다)
        assertThat(summary.games().get("starrail").codes()).isNull();
        assertThat(summary.games().get("starrail").broadcasts()).isEmpty();
        assertThat(summary.games().get("zzz").codes()).isEmpty();
        assertThat(summary.games().get("bluearchive").codes()).containsExactly("5YEARSWITHSENSEI");
        assertThat(summary.games().get("eternalreturn").codes()).containsExactly("S13GLORYSTART", "KGA26ESPORTS");
        assertThat(summary.games().get("eternalreturn").broadcasts()).isNull();
        // 실버 팰리스는 리딤코드와 특별방송
        assertThat(summary.games().get("silverpalace").codes()).containsExactly("SILVERPALACE1214");
        assertThat(summary.games().get("silverpalace").broadcasts()).isEmpty();
        assertThat(summary.games().get("silverpalace").rewards()).isNull();
        NewsSummary.Game limbusNews = summary.games().get("limbus");
        assertThat(limbusNews.rewards()).containsExactly("690899935132911478#0");
        assertThat(limbusNews.codes()).isNull();
        assertThat(limbusNews.broadcasts()).isNull();
    }

    @Test
    void silverPalaceRewardPostsCountAsNewsOfTheCodesScreen() {
        when(silverPalaceRewards.rewards()).thenReturn(new SilverPalaceRewardList(List.of(new SilverPalaceRewardList.Reward("Ugkx_sorry00", "mail", "Compensation", List.of("리액터 결정 ×300"), List.of(), null, null, null, null)), NOW, false));
        assertThat(service().summary().games().get("silverpalace").codes()).containsExactly("SILVERPALACE1214", "Ugkx_sorry00");
        // 켜 두었는데 아직 못 받았으면 모르는 것으로
        when(silverPalaceRewards.rewards()).thenReturn(new SilverPalaceRewardList(List.of(), null, false));
        when(silverPalaceRewards.enabled()).thenReturn(true);
        assertThat(service().summary().games().get("silverpalace").codes()).isNull();
    }

    @Test
    void offFeaturesAreUnknown() {
        when(broadcastProperties.enabled()).thenReturn(false);
        when(limbus.rewards()).thenReturn(new LimbusRewardList(List.of(), null, false));
        when(blueArchive.codesForPage()).thenReturn(new RedeemCodes("bluearchive", false, List.of(), null, false));
        NewsSummary summary = service().summary();
        assertThat(summary.games().values()).allSatisfy(game -> assertThat(game.broadcasts()).isNull());
        assertThat(summary.games().get("limbus").rewards()).isNull();
        assertThat(summary.games().get("bluearchive").codes()).isNull();
    }
}
