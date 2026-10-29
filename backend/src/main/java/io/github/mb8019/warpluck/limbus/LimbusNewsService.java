package io.github.mb8019.warpluck.limbus;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import io.github.mb8019.warpluck.notify.VideoNotifier;
import io.github.mb8019.warpluck.notify.WalpurgisNotifier;
import io.github.mb8019.warpluck.notify.YoutubeFeed;
import io.github.mb8019.warpluck.notify.YoutubeNotifyProperties;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * 림버스 컴퍼니 소식 화면. 스팀 공지와 공식 유튜브 영상을 refresh(기본 30분)마다 받아 두고, 화면은 받아 둔 것을 본다
 * (화면을 연다고 바깥에 묻지 않는다). 한 곳을 받지 못하면 그곳은 예전 것을 그대로 보여 주고 checkEvery 뒤에 다시 해 본다.
 * 받을 때마다 가장 최근 발푸르기스의 밤을 디스코드 알림(WalpurgisNotifier)에 넘긴다.
 */
@Component
public class LimbusNewsService implements SchedulingConfigurer {

    private static final Logger log = LoggerFactory.getLogger(LimbusNewsService.class);
    static final int ANNOUNCEMENTS = 12;
    static final int VIDEOS = 8;
    /** 일정의 같은 날 안에서 보여 줄 순서 */
    private static final List<String> KIND_ORDER = List.of("walpurgis", "season", "identity", "ego", "extraction", "update", "event");

    /** 받아 둔 것. 통째로 바꿔 끼운다 */
    private record State(List<SteamNews.Post> posts, List<YoutubeFeed.Video> videos, Instant checkedAt, boolean stale) {
    }

    private final RestClient restClient;
    private final YoutubeFeed youtube;
    private final YoutubeNotifyProperties youtubeProperties;
    private final LimbusProperties properties;
    private final WalpurgisNotifier walpurgisNotifier;
    private final Clock clock;
    private final List<String> keywords;
    private volatile State state = new State(List.of(), List.of(), null, false);

    @Autowired
    public LimbusNewsService(RestClient steamRestClient, YoutubeFeed youtube, YoutubeNotifyProperties youtubeProperties,
            LimbusProperties properties, WalpurgisNotifier walpurgisNotifier) {
        this(steamRestClient, youtube, youtubeProperties, properties, walpurgisNotifier, Clock.systemUTC());
    }

    LimbusNewsService(RestClient restClient, YoutubeFeed youtube, YoutubeNotifyProperties youtubeProperties, LimbusProperties properties,
            WalpurgisNotifier walpurgisNotifier, Clock clock) {
        this.restClient = restClient;
        this.youtube = youtube;
        this.youtubeProperties = youtubeProperties;
        this.properties = properties;
        this.walpurgisNotifier = walpurgisNotifier;
        this.clock = clock;
        this.keywords = VideoNotifier.keywords(youtubeProperties.keywords());
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        if (properties.enabled()) {
            Duration every = properties.checkEvery() == null ? Duration.ofMinutes(5) : properties.checkEvery();
            registrar.addFixedDelayTask(new FixedDelayTask(this::scheduled, every, Duration.ofSeconds(5)));
        }
    }

    void scheduled() {
        try {
            tick();
        } catch (RuntimeException e) {
            log.warn("limbus news check failed: {}", e.getClass().getSimpleName());
        }
    }

    /** 받을 때가 됐으면(또는 지난번에 한 곳이라도 못 받았으면) 받고, 발푸르기스의 밤 알림을 넘긴다 */
    void tick() {
        if (!properties.enabled()) {
            return;
        }
        Instant now = clock.instant();
        State current = state;
        Duration refresh = properties.refresh() == null ? Duration.ofMinutes(30) : properties.refresh();
        if (current.checkedAt() == null || current.stale() || !now.isBefore(current.checkedAt().plus(refresh))) {
            refresh(now);
        }
        LimbusNews.Walpurgis walpurgis = walpurgis(state);
        if (properties.walpurgisAlerts() && walpurgis != null && walpurgis.number() != null) {
            walpurgisNotifier.announce(walpurgis.number(), walpurgis.startDate(), walpurgis.announcedAt(), walpurgis.url(), walpurgis.names());
        }
    }

    void refresh(Instant now) {
        State current = state;
        Optional<List<SteamNews.Post>> posts = steamPosts();
        Optional<List<YoutubeFeed.Video>> videos = channel() == null ? Optional.of(List.of()) : youtube.videos(channel());
        boolean any = posts.isPresent() || videos.isPresent();
        state = new State(posts.orElse(current.posts()), videos.orElse(current.videos()), any ? now : current.checkedAt(),
                posts.isEmpty() || videos.isEmpty());
        if (posts.isEmpty() || videos.isEmpty()) {
            log.info("limbus news: {}{}", posts.isEmpty() ? "steam news unavailable " : "", videos.isEmpty() ? "youtube feed unavailable" : "");
        }
    }

    private Optional<List<SteamNews.Post>> steamPosts() {
        try {
            URI uri = UriComponentsBuilder.fromUriString(properties.steamNewsUrl().strip())
                    .queryParam("appid", properties.appId())
                    .queryParam("count", Math.max(1, Math.min(properties.posts(), 100)))
                    .queryParam("maxlength", 0)
                    .queryParam("feeds", "steam_community_announcements")
                    .build()
                    .toUri();
            byte[] body = restClient.get().uri(uri).retrieve().body(byte[].class);
            if (body == null) {
                return Optional.empty();
            }
            return Optional.of(SteamNews.parse(JsonMapper.shared().readTree(body)));
        } catch (RestClientException | JacksonException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private String channel() {
        String id = youtubeProperties.channelId() == null ? "" : youtubeProperties.channelId().strip();
        return id.matches("UC[A-Za-z0-9_-]{22}") ? id : null;
    }

    /** 화면에 줄 소식 (받아 둔 것으로, 지금 시각 기준의 일정) */
    public LimbusNews news() {
        State current = state;
        Instant now = clock.instant();
        List<LimbusNews.Announcement> announcements = current.posts().stream()
                .limit(ANNOUNCEMENTS)
                .map(post -> new LimbusNews.Announcement(post.gid(), post.title(), SteamNews.kind(post.title()), post.postedAt(),
                        SteamNews.url(properties.appId(), post.gid()), SteamNews.firstImage(post.contents(), properties.steamImageUrl())))
                .toList();
        List<LimbusNews.Video> videos = limbusVideos(current.videos()).stream()
                .limit(VIDEOS)
                .map(video -> new LimbusNews.Video(video.id(), video.title(), video.url(), video.published(), video.thumbnail()))
                .toList();
        LimbusNews.Walpurgis walpurgis = walpurgis(current);
        return new LimbusNews(announcements, videos, schedule(current, walpurgis, now), walpurgis, current.checkedAt(), current.stale());
    }

    /** 제목이 맞는 영상. 같은 제목의 일반 영상이 있으면 쇼츠는 뺀다 */
    private List<YoutubeFeed.Video> limbusVideos(List<YoutubeFeed.Video> videos) {
        List<YoutubeFeed.Video> matching = videos.stream().filter(video -> VideoNotifier.titleMatches(video.title(), keywords)).toList();
        Set<String> regular = new HashSet<>();
        matching.stream().filter(video -> !video.shorts()).forEach(video -> regular.add(VideoNotifier.normalize(video.title())));
        return matching.stream().filter(video -> !video.shorts() || !regular.contains(VideoNotifier.normalize(video.title()))).toList();
    }

    private List<VideoSchedule.Entry> entries(State current) {
        Map<String, VideoSchedule.Entry> unique = new LinkedHashMap<>();
        for (YoutubeFeed.Video video : limbusVideos(current.videos())) {
            VideoSchedule.parse(video).ifPresent(entry -> unique.putIfAbsent(key(entry.date(), entry.kind(), entry.title()), entry));
        }
        return List.copyOf(unique.values());
    }

    private static String key(LocalDate date, String kind, String title) {
        return date + "|" + kind + "|" + VideoNotifier.normalize(title);
    }

    /** 오늘(한국 시간) 이후의 일정과, 끝나는 때를 아는 진행 중인 일정 */
    private List<LimbusNews.Schedule> schedule(State current, LimbusNews.Walpurgis walpurgis, Instant now) {
        LocalDate today = now.atZone(VideoSchedule.KST).toLocalDate();
        List<VideoSchedule.Entry> entries = entries(current);
        Map<String, LimbusNews.Schedule> out = new LinkedHashMap<>();
        // 발푸밤 시작을 먼저 넣는다 (같은 날의 신규 인격보다 앞에 보이게)
        if (walpurgis != null && walpurgis.startDate() != null && !walpurgis.startDate().isBefore(today)) {
            String title = walpurgis.number() == null ? "발푸르기스의 밤 시작" : "제" + walpurgis.number() + "회 발푸르기스의 밤 시작";
            out.put(key(walpurgis.startDate(), "walpurgis", "start"),
                    new LimbusNews.Schedule(walpurgis.startDate(), null, "walpurgis", title, List.of(), walpurgis.url()));
        }
        for (VideoSchedule.Entry entry : entries) {
            boolean upcoming = !entry.date().isBefore(today);
            boolean ongoing = entry.until() != null && now.isBefore(entry.until()) && !entry.date().isAfter(today);
            if (upcoming || ongoing) {
                out.putIfAbsent(key(entry.date(), entry.kind(), entry.title()),
                        new LimbusNews.Schedule(entry.date(), entry.until(), entry.kind(), entry.title(), entry.names(), entry.url()));
            }
        }
        for (SteamNews.Post post : current.posts()) {
            LocalDate date = SteamNews.titleDate(post.title());
            String kind = SteamNews.kind(post.title());
            if (date == null || date.isBefore(today) || !List.of("extraction", "update", "event").contains(kind)) {
                continue;
            }
            if (kind.equals("extraction") && entries.stream().anyMatch(entry -> entry.date().equals(date)
                    && List.of("identity", "ego", "extraction", "walpurgis").contains(entry.kind()))) {
                // 같은 날 유튜브 설명에 한국어 이름이 있으면 그쪽을 쓴다
                continue;
            }
            String title = switch (kind) {
                case "update" -> "정기 업데이트";
                case "extraction" -> post.title().contains("E.G.O") ? "신규 E.G.O 미리보기" : "신규 인격 미리보기";
                default -> post.title();
            };
            String schedKind = kind.equals("extraction") ? (post.title().contains("E.G.O") ? "ego" : "identity") : kind;
            out.putIfAbsent(key(date, schedKind, title),
                    new LimbusNews.Schedule(date, null, schedKind, title, List.of(), SteamNews.url(properties.appId(), post.gid())));
        }
        List<LimbusNews.Schedule> sorted = new ArrayList<>(out.values());
        sorted.sort(Comparator.comparing(LimbusNews.Schedule::date).thenComparing(item -> order(item.kind())));
        return List.copyOf(sorted);
    }

    private static int order(String kind) {
        int index = KIND_ORDER.indexOf(kind);
        return index < 0 ? KIND_ORDER.size() : index;
    }

    /** 공지·영상에 나온 가장 큰 회차의 발푸르기스의 밤. 없으면 null */
    private LimbusNews.Walpurgis walpurgis(State current) {
        Integer number = null;
        for (SteamNews.Post post : current.posts()) {
            number = max(number, SteamNews.walpurgisNumber(post.title()));
        }
        List<YoutubeFeed.Video> videos = limbusVideos(current.videos());
        for (YoutubeFeed.Video video : videos) {
            number = max(number, SteamNews.walpurgisNumber(video.title() + "\n" + video.description()));
        }
        if (number == null) {
            return null;
        }
        int n = number;
        List<SteamNews.Post> posts = current.posts().stream()
                .filter(post -> Objects.equals(SteamNews.walpurgisNumber(post.title()), n))
                .sorted(Comparator.comparing(SteamNews.Post::postedAt))
                .toList();
        List<YoutubeFeed.Video> related = videos.stream()
                .filter(video -> Objects.equals(SteamNews.walpurgisNumber(video.title() + "\n" + video.description()), n))
                .toList();
        Instant announcedAt = null;
        for (SteamNews.Post post : posts) {
            announcedAt = announcedAt == null || post.postedAt().isBefore(announcedAt) ? post.postedAt() : announcedAt;
        }
        for (YoutubeFeed.Video video : related) {
            if (video.published() != null && (announcedAt == null || video.published().isBefore(announcedAt))) {
                announcedAt = video.published();
            }
        }
        LocalDate start = posts.stream().map(post -> SteamNews.titleDate(post.title())).filter(Objects::nonNull).findFirst()
                .orElseGet(() -> related.stream().map(VideoSchedule::parse).flatMap(Optional::stream).map(VideoSchedule.Entry::date)
                        .findFirst().orElse(null));
        // 기간·픽업이 이미지로 들어 있는 이벤트 공지를 먼저, 없으면 날짜가 적힌 공지, 그다음 아무 공지
        SteamNews.Post main = posts.stream().filter(post -> post.title().toLowerCase(Locale.ROOT).contains("new event")).findFirst()
                .or(() -> posts.stream().filter(post -> SteamNews.titleDate(post.title()) != null).findFirst())
                .or(() -> posts.stream().findFirst())
                .orElse(null);
        String url = main != null ? SteamNews.url(properties.appId(), main.gid())
                : related.stream().filter(video -> !video.shorts()).map(YoutubeFeed.Video::url).findFirst()
                        .orElse(related.isEmpty() ? null : related.getFirst().url());
        String image = main == null ? null : SteamNews.firstImage(main.contents(), properties.steamImageUrl());
        if (image == null) {
            image = posts.stream().map(post -> SteamNews.firstImage(post.contents(), properties.steamImageUrl())).filter(Objects::nonNull)
                    .findFirst().orElse(null);
        }
        String pv = posts.stream().map(post -> SteamNews.youtubeId(post.contents())).filter(Objects::nonNull)
                .map(id -> "https://www.youtube.com/watch?v=" + id).findFirst()
                .orElseGet(() -> related.stream().filter(video -> !video.shorts()).map(YoutubeFeed.Video::url).findFirst().orElse(null));
        Set<String> names = new LinkedHashSet<>();
        if (start != null) {
            for (VideoSchedule.Entry entry : entries(current)) {
                if (entry.date().equals(start)) {
                    names.addAll(entry.names());
                }
            }
        }
        String title = main != null ? main.title() : related.isEmpty() ? "" : related.getFirst().title();
        return new LimbusNews.Walpurgis(n, start, title, announcedAt, url, image, pv,
                names.stream().limit(VideoSchedule.MAX_NAMES).toList());
    }

    private static Integer max(Integer a, Integer b) {
        if (a == null) {
            return b;
        }
        return b == null ? a : Math.max(a, b);
    }
}
