package io.github.mb8019.warpluck.agenda;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import io.github.mb8019.warpluck.bluearchive.BlueArchiveCouponService;
import io.github.mb8019.warpluck.bluearchive.FutureSchedule;
import io.github.mb8019.warpluck.bluearchive.MollulogFutureService;
import io.github.mb8019.warpluck.broadcast.Broadcast;
import io.github.mb8019.warpluck.broadcast.BroadcastList;
import io.github.mb8019.warpluck.broadcast.BroadcastProperties;
import io.github.mb8019.warpluck.broadcast.BroadcastService;
import io.github.mb8019.warpluck.codes.RedeemCodeService;
import io.github.mb8019.warpluck.codes.RedeemCodes;
import io.github.mb8019.warpluck.endgame.EndgameSchedule;
import io.github.mb8019.warpluck.endgame.EndgameService;
import io.github.mb8019.warpluck.eternalreturn.EternalReturnCouponService;
import io.github.mb8019.warpluck.game.Game;
import io.github.mb8019.warpluck.limbus.LimbusNews;
import io.github.mb8019.warpluck.limbus.LimbusNewsService;
import io.github.mb8019.warpluck.limbus.LimbusRewardList;
import io.github.mb8019.warpluck.limbus.LimbusRewardService;
import io.github.mb8019.warpluck.lostark.LostArkNews;
import io.github.mb8019.warpluck.lostark.LostArkNewsService;
import io.github.mb8019.warpluck.silverpalace.SilverPalaceCodeService;
import io.github.mb8019.warpluck.silverpalace.SilverPalaceRewardList;
import io.github.mb8019.warpluck.silverpalace.SilverPalaceRewardService;
import io.github.mb8019.warpluck.trickcal.TrickcalCouponService;

/**
 * "오늘 한눈에" 화면의 일정 모음. 화면마다 따로 받아 두는 목록(리딤코드·쿠폰, 특별방송, 블루 아카이브 미래시, 스타레일 고난이도 기수,
 * 림버스 우편 보상·일정)에서 앞으로 HORIZON 안에 일어나는 일만 골라 한 줄씩으로 만든다.
 * 받아 둔 것만 읽는다 (오래됐으면 화면처럼 뒤에서 다시 받는다): 방문자가 늘어도 바깥 사이트에 더 묻지 않는다.
 * 원신·젠레스·명조의 고난이도 초기화는 공식 일정이 없어서 여기 없다: 화면이 일퀘 체크와 같은 규칙(기준일)으로 더한다
 */
@Service
public class AgendaService {

    /** 이만큼 뒤까지의 일정을 준다 */
    static final Duration HORIZON = Duration.ofDays(30);
    /** 시작하고 이 시간이 지난 방송은 지난 방송으로 본다 (특별방송 화면과 같다) */
    static final Duration LIVE = Duration.ofHours(2);
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    /** 보상·학생 이름은 이만큼만 보여 준다 */
    private static final int MAX_DETAIL = 4;

    private final RedeemCodeService redeemCodes;
    private final BlueArchiveCouponService blueArchiveCoupons;
    private final EternalReturnCouponService eternalReturnCoupons;
    private final SilverPalaceCodeService silverPalaceCodes;
    private final TrickcalCouponService trickcalCoupons;
    private final BroadcastService broadcasts;
    private final BroadcastProperties broadcastProperties;
    private final MollulogFutureService futures;
    private final EndgameService endgame;
    private final LimbusRewardService limbusRewards;
    private final LimbusNewsService limbusNews;
    private final SilverPalaceRewardService silverPalaceRewards;
    private final LostArkNewsService lostArkNews;
    private final Clock clock;

    @Autowired
    public AgendaService(RedeemCodeService redeemCodes, BlueArchiveCouponService blueArchiveCoupons, EternalReturnCouponService eternalReturnCoupons,
            SilverPalaceCodeService silverPalaceCodes, TrickcalCouponService trickcalCoupons, BroadcastService broadcasts, BroadcastProperties broadcastProperties, MollulogFutureService futures, EndgameService endgame,
            LimbusRewardService limbusRewards, LimbusNewsService limbusNews, SilverPalaceRewardService silverPalaceRewards,
            LostArkNewsService lostArkNews) {
        this(redeemCodes, blueArchiveCoupons, eternalReturnCoupons, silverPalaceCodes, trickcalCoupons, broadcasts, broadcastProperties, futures, endgame, limbusRewards, limbusNews,
                silverPalaceRewards, lostArkNews, Clock.systemUTC());
    }

    AgendaService(RedeemCodeService redeemCodes, BlueArchiveCouponService blueArchiveCoupons, EternalReturnCouponService eternalReturnCoupons,
            SilverPalaceCodeService silverPalaceCodes, TrickcalCouponService trickcalCoupons, BroadcastService broadcasts, BroadcastProperties broadcastProperties, MollulogFutureService futures, EndgameService endgame,
            LimbusRewardService limbusRewards, LimbusNewsService limbusNews, SilverPalaceRewardService silverPalaceRewards,
            LostArkNewsService lostArkNews, Clock clock) {
        this.redeemCodes = redeemCodes;
        this.blueArchiveCoupons = blueArchiveCoupons;
        this.eternalReturnCoupons = eternalReturnCoupons;
        this.silverPalaceCodes = silverPalaceCodes;
        this.trickcalCoupons = trickcalCoupons;
        this.broadcasts = broadcasts;
        this.broadcastProperties = broadcastProperties;
        this.futures = futures;
        this.endgame = endgame;
        this.limbusRewards = limbusRewards;
        this.limbusNews = limbusNews;
        this.silverPalaceRewards = silverPalaceRewards;
        this.lostArkNews = lostArkNews;
        this.clock = clock;
    }

    /** 그 게임들의 일정만 (화면이 아는 게임만 준다: 모르는 게임의 일정을 받은 예전 화면은 그리다가 멈춘다) */
    public Agenda agenda(Set<String> games) {
        Agenda all = agenda();
        return new Agenda(all.items().stream().filter(item -> games.contains(item.game())).toList(), all.generatedAt());
    }

    public Agenda agenda() {
        Instant now = clock.instant();
        Instant end = now.plus(HORIZON);
        // 같은 번호가 두 번 나오면 먼저 것만 (한 목록에 같은 코드가 두 번 있는 경우 등)
        Map<String, Agenda.Item> items = new LinkedHashMap<>();
        for (Game game : Game.values()) {
            codes(game.slug(), redeemCodes.codesForPage(game), now, end, items);
        }
        codes("bluearchive", blueArchiveCoupons.codesForPage(), now, end, items);
        codes("eternalreturn", eternalReturnCoupons.codesForPage(), now, end, items);
        codes("silverpalace", silverPalaceCodes.codesForPage(), now, end, items);
        codes("trickcal", trickcalCoupons.codes(), now, end, items);
        if (broadcastProperties.enabled()) {
            for (String game : BroadcastService.GAMES) {
                broadcasts(broadcasts.list(game), now, end, items);
            }
        }
        futures(futures.scheduleForPage(), now, end, items);
        endgame(endgame.schedule(), now, end, items);
        rewards(limbusRewards.rewards(), now, end, items);
        silverPalaceRewards(silverPalaceRewards.rewards(), now, end, items);
        schedule(limbusNews.news(), now, end, items);
        lostArk(lostArkNews.news(), now, end, items);
        List<Agenda.Item> sorted = items.values().stream()
                .sorted(Comparator.comparing(Agenda.Item::at).thenComparing(Agenda.Item::game).thenComparing(Agenda.Item::id))
                .toList();
        return new Agenda(sorted, now);
    }

    private static boolean within(Instant at, Instant now, Instant end) {
        return at != null && at.isAfter(now) && !at.isAfter(end);
    }

    private static void add(Map<String, Agenda.Item> items, Agenda.Item item) {
        items.putIfAbsent(item.id(), item);
    }

    /**
     * 기한을 아는 코드·쿠폰의 마감 (호요버스 코드는 대부분 기한을 몰라서 없다).
     * 시각까지 아는 목록(블루 아카이브·이터널 리턴·실버 팰리스)과 시각이 있는 값은 그 시각으로 준다. 날짜만 아는 목록은 그날 끝을
     * UTC 0시로 받아 두므로(리딤코드 화면이 "10월 30일까지"로 보여 주는 값) 그 날짜의 날짜만 아는 일정으로 준다
     */
    private static void codes(String game, RedeemCodes list, Instant now, Instant end, Map<String, Agenda.Item> items) {
        if (list == null || !list.supported() || list.checkedAt() == null) {
            return;
        }
        boolean timed = game.equals("bluearchive") || game.equals("eternalreturn") || game.equals("silverpalace");
        for (RedeemCodes.Code code : list.codes()) {
            Instant expires = code.expiresAt();
            if (!within(expires, now, end)) {
                continue;
            }
            boolean dateOnly = !timed && expires.getEpochSecond() % 86_400 == 0 && expires.getNano() == 0;
            Instant at = dateOnly ? expires.minusMillis(1).atZone(ZoneOffset.UTC).toLocalDate().atStartOfDay(KST).toInstant() : expires;
            add(items, new Agenda.Item("code:" + game + ":" + code.code(), game, "code-end", code.code(), few(code.rewards()), at, dateOnly, false,
                    "codes", null));
        }
    }

    /** 다가오는 방송과 방송 중인 것 (시각을 모르는 방송은 날짜에 넣을 수 없어서 뺀다) */
    private static void broadcasts(BroadcastList list, Instant now, Instant end, Map<String, Agenda.Item> items) {
        if (list == null || list.checkedAt() == null) {
            return;
        }
        for (Broadcast broadcast : list.broadcasts()) {
            Instant start = broadcast.startsAt();
            if (start != null && now.isBefore(start.plus(LIVE)) && !start.isAfter(end)) {
                add(items, new Agenda.Item("broadcast:" + broadcast.id(), broadcast.game(), "broadcast", broadcast.title(), null, start, false, false,
                        "broadcasts", broadcast.watchUrl()));
            }
        }
    }

    /**
     * 블루 아카이브 미래시: 모집(픽업 학생)의 시작·마감과 총력전·대결전의 시작·끝.
     * 모집은 기간이 같은 학생끼리 한 줄로 묶는다 ("코코로, 코토네 모집 시작")
     */
    private static void futures(FutureSchedule schedule, Instant now, Instant end, Map<String, Agenda.Item> items) {
        if (schedule == null || schedule.checkedAt() == null) {
            return;
        }
        for (FutureSchedule.Content content : schedule.contents()) {
            String event = content.spoiler() ? null : content.name();
            Map<List<Instant>, List<String>> pickups = new LinkedHashMap<>();
            for (FutureSchedule.Recruitment recruitment : content.recruitments()) {
                // 이벤트 배포 학생(given)은 모집으로 얻는 학생이 아니라서 뺀다
                if (!recruitment.pickup() || "given".equals(recruitment.type()) || recruitment.student() == null
                        || recruitment.student().isBlank()) {
                    continue;
                }
                Instant since = recruitment.since() != null ? recruitment.since() : content.startAt();
                Instant until = recruitment.until() != null ? recruitment.until() : content.endAt();
                if (since == null) {
                    continue;
                }
                pickups.computeIfAbsent(java.util.Arrays.asList(since, until), key -> new ArrayList<>()).add(recruitment.student());
            }
            pickups.forEach((window, students) -> {
                Instant since = window.get(0);
                Instant until = window.get(1);
                String names = few(students);
                String key = content.id() + ":" + since.getEpochSecond();
                if (within(since, now, end)) {
                    add(items, new Agenda.Item("pickup-start:" + key, "bluearchive", "pickup-start", names, event, since, false, !content.confirmed(),
                            "futures", null));
                } else if (!since.isAfter(now) && within(until, now, end)) {
                    add(items, new Agenda.Item("pickup-end:" + key, "bluearchive", "pickup-end", names, event, until, false, !content.confirmed(),
                            "futures", null));
                }
            });
            String raid = FutureSchedule.raidLabel(content);
            if (raid != null && content.startAt() != null) {
                String title = raid + " · " + content.name();
                if (within(content.startAt(), now, end)) {
                    add(items, new Agenda.Item("raid-start:" + content.id(), "bluearchive", "raid-start", title, null, content.startAt(), false,
                            !content.confirmed(), "futures", null));
                } else if (!content.startAt().isAfter(now) && within(content.endAt(), now, end)) {
                    add(items, new Agenda.Item("raid-end:" + content.id(), "bluearchive", "raid-end", title, null, content.endAt(), false,
                            !content.confirmed(), "futures", null));
                }
            }
        }
    }

    /** 스타레일 고난이도 콘텐츠: 지금 열린 기수가 끝나는 때 (그때 다음 기수로 바뀐다) */
    private static void endgame(EndgameSchedule schedule, Instant now, Instant end, Map<String, Agenda.Item> items) {
        if (schedule == null || schedule.checkedAt() == null) {
            return;
        }
        for (EndgameSchedule.Season season : schedule.seasons()) {
            if (season.startsAt() != null && !season.startsAt().isAfter(now) && within(season.endsAt(), now, end)) {
                add(items, new Agenda.Item("endgame:" + schedule.game() + ":" + season.mode() + ":" + season.endsAt().getEpochSecond(), schedule.game(),
                        "endgame-end", season.title(), season.name(), season.endsAt(), false, false, "checklist", null));
            }
        }
    }

    /** 림버스 컴퍼니 우편 보상 마감 */
    private static void rewards(LimbusRewardList list, Instant now, Instant end, Map<String, Agenda.Item> items) {
        if (list == null || list.checkedAt() == null) {
            return;
        }
        for (LimbusRewardList.Reward reward : list.rewards()) {
            if (within(reward.until(), now, end)) {
                add(items, new Agenda.Item("reward:" + reward.id(), "limbus", "reward-end", reward.items(), reward.name(), reward.until(), false, false,
                        "luck", reward.url()));
            }
        }
    }

    /** 실버 팰리스 공식 유튜브 게시물의 보상 마감 (기한이 글에 적힌 것만) */
    private static void silverPalaceRewards(SilverPalaceRewardList list, Instant now, Instant end, Map<String, Agenda.Item> items) {
        if (list == null || list.checkedAt() == null) {
            return;
        }
        for (SilverPalaceRewardList.Reward reward : list.rewards()) {
            if (within(reward.until(), now, end)) {
                String what = few(reward.codes().isEmpty() ? reward.items() : reward.codes());
                add(items, new Agenda.Item("reward:" + reward.id(), "silverpalace", "reward-end", what == null ? reward.title() : what,
                        reward.title(), reward.until(), false, false, "codes", reward.url()));
            }
        }
    }

    /** 림버스 컴퍼니 일정 (신규 인격·E.G.O, 업데이트, 발푸르기스의 밤): 날짜만 안다. 오늘 것도 넣는다 */
    private static void schedule(LimbusNews news, Instant now, Instant end, Map<String, Agenda.Item> items) {
        if (news == null || news.checkedAt() == null) {
            return;
        }
        LocalDate today = now.atZone(KST).toLocalDate();
        LocalDate last = end.atZone(KST).toLocalDate();
        for (LimbusNews.Schedule entry : news.schedule()) {
            LocalDate date = entry.date();
            if (date == null || date.isBefore(today) || date.isAfter(last)) {
                continue;
            }
            add(items, new Agenda.Item("schedule:limbus:" + date + ":" + entry.kind() + ":" + entry.title(), "limbus", "schedule", entry.title(),
                    entry.names() == null || entry.names().isEmpty() ? null : few(entry.names()), date.atStartOfDay(KST).toInstant(), true, false,
                    "futures", entry.url()));
        }
    }

    /** 로스트아크: 이벤트 마감(따로 적힌 보상 수령 마감도)과 점검 시작. 상점 판매는 뺀다 */
    private static void lostArk(LostArkNews news, Instant now, Instant end, Map<String, Agenda.Item> items) {
        if (news == null || news.checkedAt() == null) {
            return;
        }
        for (LostArkNews.Event event : news.events()) {
            if (within(event.endsAt(), now, end)) {
                add(items, new Agenda.Item("event:lostark:" + event.id(), "lostark", "event-end", event.title(), null, event.endsAt(), false, false, "news",
                        event.url()));
            }
            for (LostArkNews.Extra extra : event.extra()) {
                if (within(extra.endsAt(), now, end) && !extra.endsAt().equals(event.endsAt())) {
                    add(items, new Agenda.Item("event:lostark:" + event.id() + ":" + extra.label(), "lostark", "event-end", event.title(), extra.label(),
                            extra.endsAt(), false, false, "news", event.url()));
                }
            }
        }
        for (LostArkNews.Maintenance one : news.maintenance()) {
            if (within(one.startsAt(), now, end)) {
                add(items, new Agenda.Item("maintenance:lostark:" + one.id(), "lostark", "maintenance", one.title(), null, one.startsAt(), false, false, "news",
                        one.url()));
            }
        }
    }

    /** "A · B · C · D 외 2" */
    private static String few(List<String> values) {
        if (values == null || values.isEmpty()) {
            return null;
        }
        List<String> clean = values.stream().filter(value -> value != null && !value.isBlank()).map(String::strip).distinct().toList();
        if (clean.isEmpty()) {
            return null;
        }
        String shown = clean.stream().limit(MAX_DETAIL).collect(Collectors.joining(" · "));
        return clean.size() > MAX_DETAIL ? shown + " 외 " + (clean.size() - MAX_DETAIL) : shown;
    }
}
