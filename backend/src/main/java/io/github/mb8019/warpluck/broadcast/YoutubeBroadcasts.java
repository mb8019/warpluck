package io.github.mb8019.warpluck.broadcast;

import java.text.Normalizer;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.mb8019.warpluck.notify.YoutubeFeed;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * 공식 유튜브 채널에 예약된 특별방송 라이브. 채널 RSS에서 방송 영상을 고르고, 시작 시각은 영상 페이지의
 * liveBroadcastDetails.startTimestamp에서 읽는다 (RSS에는 예약한 때만 있고 방송 시각은 없다).
 * <ul>
 * <li>원신 "원신｜7.2 버전 특별 방송", 스타레일 "〈붕괴: 스타레일〉 4.7 버전 「…」 프리뷰 스페셜 프로그램",
 * 젠레스 "〈젠레스 존 제로〉 3.3 버전 「…」 특별 방송", 명조 "『명조:워더링 웨이브』 3.8 버전 프리뷰 특별 방송": 버전으로 공지와 맞춘다
 * <li>블루 아카이브 한섭 "[블루 아카이브] 키보토스 라이브 ~4.5주년 특별 생방송~", 일섭은 페스·주년 방송만
 * ("ブルアカふぇす！… スペシャルステージ Day1", "ブルーアーカイブ5.5周年生放送"): 버전이 없어서 시작 시각으로 공지와 맞춘다
 * </ul>
 * 명조는 공식 공지에 방송 일정이 없어서 유튜브가 유일한 출처다.
 */
final class YoutubeBroadcasts {

    /** 게임마다 방송 영상 제목 (버전이 있는 게임은 group 1이 버전) */
    private record Rule(Pattern title, Pattern exclude, String kind) {
    }

    private static final Pattern VERSION_NAME = Pattern.compile("「([^」]{1,40})」");
    private static final Map<String, Rule> RULES = Map.of(
            "genshin", new Rule(Pattern.compile("원신.*?(\\d{1,2}\\.\\d{1,2})\\s*버전\\s*특별\\s*방송"),
                    Pattern.compile("라디오|하이라이트|다시\\s*보기|요약|PV|예고"), "특별 방송"),
            "starrail", new Rule(Pattern.compile("(\\d{1,2}\\.\\d{1,2})\\s*버전.*?프리뷰\\s*스페셜\\s*프로그램"),
                    Pattern.compile("돌아보기|하이라이트|다시\\s*보기|요약|PV|예고"), "프리뷰 스페셜 프로그램"),
            "zzz", new Rule(Pattern.compile("젠레스\\s*존\\s*제로.*?(\\d{1,2}\\.\\d{1,2})\\s*버전.*?특별\\s*방송"),
                    Pattern.compile("하이라이트|다시\\s*보기|요약|PV|예고"), "특별 방송"),
            "wuwa", new Rule(Pattern.compile("명조.*?(\\d{1,2}\\.\\d{1,2})\\s*버전\\s*(?:프리뷰\\s*)?특별\\s*방송"),
                    Pattern.compile("카운트다운|하이라이트|다시\\s*보기|요약|PV|예고"), "프리뷰 특별 방송"),
            "eternalreturn", new Rule(Pattern.compile("개발팀과의\\s*만남|쇼케이스|업데이트\\s*(?:프리뷰|방송)|특별\\s*방송"),
                    Pattern.compile("하이라이트|다시\\s*보기|요약|PV|예고|쇼츠|#shorts", Pattern.CASE_INSENSITIVE), null),
            // 메이플스토리: "Maple Now | 김창섭 디렉터 (26.11.12)", "Maple On Air | …", "2026 MapleStory SUMMER SHOWCASE - OVERDRIVE".
            // 쇼케이스 예고 영상("2026 WINTER SHOWCASE | SELECTION")과 사전답사·요약 영상은 방송이 아니다
            "maplestory", new Rule(Pattern.compile("Maple\\s*(?:Now|On\\s*Air)\\b|MapleStory\\s+(?:SUMMER|WINTER)\\s+SHOWCASE", Pattern.CASE_INSENSITIVE),
                    Pattern.compile("사전\\s*답사|하이라이트|다시\\s*보기|요약|티저|예고|스케치|쇼츠|#shorts", Pattern.CASE_INSENSITIVE), null),
            // 실버 팰리스(영어 공식 채널): "Silver Palace | Official Launch Special Preview", 다음 버전은 "… Version 1.1 Special Preview"로 올 것으로 본다.
            // 트레일러·캐릭터 데모·행사 하이라이트는 방송이 아니다
            "silverpalace", new Rule(Pattern.compile("Silver\\s*Palace.*?Special\\s+(?:Preview|Program|Broadcast)\\b", Pattern.CASE_INSENSITIVE),
                    Pattern.compile("\\b(?:Trailer|Demo|Highlights?|Recap|Teaser|Countdown)\\b|#shorts", Pattern.CASE_INSENSITIVE), null),
            // 로스트아크: "[LIVE] 로스트아크 On Air l 2026.11.20 19:00", "[공식Live] 2026 로아온 썸머 / 2026 LOA ON SUMMER", "[공식Live] 2026 로스트아크 윈터 쇼케이스 / …".
            // 같은 방송의 영어 자막·문자중계 채널과, 대괄호가 없는 예고 영상("2026 윈터 쇼케이스 사전 안내")은 뺀다
            "lostark", new Rule(Pattern.compile("^\\s*\\[(?:공식\\s*)?Live].*?(?:On\\s*Air|로아온|LOA\\s*ON|쇼케이스|SHOWCASE)", Pattern.CASE_INSENSITIVE),
                    Pattern.compile("Eng\\s*Sub|문자\\s*중계|하이라이트|다시\\s*보기|요약|쇼츠|#shorts", Pattern.CASE_INSENSITIVE), null),
            "bluearchive-kr", new Rule(Pattern.compile("블루\\s*아카이브.*생방송"),
                    Pattern.compile("하이라이트|다시\\s*보기|요약|PV|예고|모음|쇼츠"), null),
            "bluearchive-jp", new Rule(Pattern.compile("夏のブルアカらいぶ"
                    + "|(?:ふぇす|フェス|fes|周年|あにば|アニバ|anniversary).*(?:生放送|生中継|生配信|らいぶ|ステージ|day\\s*\\d)"
                    + "|(?:生放送|生中継|生配信|らいぶ|ステージ).*(?:ふぇす|フェス|fes|周年|あにば|アニバ|anniversary)", Pattern.CASE_INSENSITIVE),
                    Pattern.compile("pv|ダイジェスト|切り抜き|告知|cm\\b|振り返り", Pattern.CASE_INSENSITIVE), null));
    /** 실버 팰리스 제목 앞의 "Silver Palace | " */
    private static final Pattern SP_PREFIX = Pattern.compile("^\\s*Silver\\s*Palace\\s*[|｜:-]\\s*", Pattern.CASE_INSENSITIVE);
    /** 로스트아크 제목 앞의 "[LIVE]"·"[공식Live]"와 뒤에 한 번 더 적는 영어 이름 (" / 2026 LOA ON SUMMER") */
    private static final Pattern LA_EXTRA = Pattern.compile("^\\s*\\[[^\\]]{1,12}]\\s*|\\s+/\\s+[^가-힣]*$");
    /** "On Air l 2026.11.20": 세로줄 대신 쓴 소문자 l */
    private static final Pattern LA_BAR = Pattern.compile("\\s+l\\s+(?=\\d)");
    /** 한섭 제목 앞의 "[블루 아카이브]" */
    private static final Pattern BA_PREFIX = Pattern.compile("^\\s*\\[블루\\s*아카이브]\\s*");
    /** 영상 페이지의 "liveBroadcastDetails":{"isLiveNow":false,"startTimestamp":"2026-11-06T11:00:00+00:00"} */
    private static final Pattern START = Pattern.compile("\"liveBroadcastDetails\":\\{[^}]{0,300}?\"startTimestamp\":\"([0-9T:+\\-.Z]{20,32})\"");
    /** 예약 화면의 "scheduledStartTime":"1793962800" (초). liveBroadcastDetails가 없을 때 */
    private static final Pattern SCHEDULED = Pattern.compile("\"scheduledStartTime\":\"(\\d{9,11})\"");
    private static final Pattern VIDEO_ID = Pattern.compile("[A-Za-z0-9_-]{11}");
    private static final Pattern CHANNEL_URL = Pattern.compile("https://www\\.youtube\\.com/(?:@[^/?#]+|channel/[^/?#]+)/?");
    private static final int MAX_TITLE = 100;
    /** 채널 "라이브" 탭 페이지의 영상 하나 (lockupViewModel) */
    private static final Pattern LOCKUP = Pattern.compile("\\{\"richItemRenderer\":\\{\"content\":\\{\"lockupViewModel\":");
    private static final Pattern CONTENT_ID = Pattern.compile("\"contentId\":\"([A-Za-z0-9_-]{11})\"");
    private static final Pattern LOCKUP_TITLE = Pattern.compile("\"lockupMetadataViewModel\":\\{\"title\":\\{\"content\":\"((?:[^\"\\\\]|\\\\.){1,400})\"");
    /** 라이브 탭에서 보는 영상 수 (RSS와 같다) */
    private static final int STREAMS_MAX = 15;
    /** 썸네일 배지. 끝난 방송은 길이("1:13:46"), 예정·방송 중은 글("Upcoming", "LIVE") */
    private static final Pattern BADGE = Pattern.compile("\"thumbnailBadgeViewModel\":\\{\"text\":\"([^\"]{1,40})\"");
    private static final Pattern DURATION = Pattern.compile("\\d{1,3}(?::\\d{2}){1,2}");
    /** 라이브 탭에서 읽은 끝난 방송: 올린 때를 몰라서 이 값으로 둔다 (시작 시각을 읽기 전에는 보여 주지 않는다) */
    static final Instant UNKNOWN_PUBLISHED = Instant.EPOCH;
    /** 라이브 탭 페이지를 받을 때의 언어 (영상 제목을 채널이 올린 그대로 받게) */
    static final Map<String, String> LANGUAGES = Map.of("genshin", "ko-KR,ko;q=0.9", "starrail", "ko-KR,ko;q=0.9", "zzz", "ko-KR,ko;q=0.9",
            "wuwa", "ko-KR,ko;q=0.9", "maplestory", "ko-KR,ko;q=0.9", "bluearchive-kr", "ko-KR,ko;q=0.9", "bluearchive-jp", "ja-JP,ja;q=0.9",
            "silverpalace", "en-US,en;q=0.9", "lostark", "ko-KR,ko;q=0.9");

    private YoutubeBroadcasts() {
    }

    /** 유튜브 방송을 볼 수 있는 출처인지 */
    static boolean supports(String source) {
        return RULES.containsKey(source);
    }

    /** 버전으로 공지와 맞추는 출처인지 (블루 아카이브는 시작 시각으로 맞춘다) */
    static boolean versioned(String source) {
        Rule rule = RULES.get(source);
        return rule != null && rule.kind() != null;
    }

    /**
     * 방송 영상 하나
     *
     * @param version 버전 (블루 아카이브는 null)
     * @param title   화면에 보여 줄 이름 (예: 3.8 버전 프리뷰 특별 방송)
     */
    record Candidate(String videoId, String version, String title, Instant published) {

        String watchUrl() {
            return "https://www.youtube.com/watch?v=" + videoId;
        }
    }

    /** RSS 영상 중 그 출처의 특별방송 (최신 먼저. 버전이 있으면 같은 버전은 최신 영상 하나) */
    static List<Candidate> candidates(String source, List<YoutubeFeed.Video> videos) {
        Rule rule = RULES.get(source);
        List<Candidate> out = new ArrayList<>();
        if (rule == null || videos == null) {
            return out;
        }
        for (YoutubeFeed.Video video : videos) {
            if (video.id() == null || !VIDEO_ID.matcher(video.id()).matches() || video.title() == null || video.shorts() || video.published() == null) {
                continue;
            }
            // 고를 때는 전각 글자를 반각으로 맞춘 제목, 보여 줄 때는 원래 제목
            String title = video.title().strip();
            String plain = Normalizer.normalize(title, Normalizer.Form.NFKC);
            Matcher matcher = rule.title().matcher(plain);
            if (!matcher.find() || rule.exclude().matcher(plain).find()) {
                continue;
            }
            if (rule.kind() == null) {
                out.add(new Candidate(video.id(), null, plainTitle(source, title), video.published()));
                continue;
            }
            String version = matcher.group(1);
            if (out.stream().noneMatch(c -> version.equals(c.version()))) {
                out.add(new Candidate(video.id(), version, versionTitle(version, title, rule.kind()), video.published()));
            }
        }
        return out;
    }

    /** "4.7 버전 「지금, 뭇별을 웃음으로」 프리뷰 스페셜 프로그램" (공지에서 만드는 이름과 같은 모양) */
    private static String versionTitle(String version, String title, String kind) {
        Matcher name = VERSION_NAME.matcher(title);
        return version + " 버전 " + (name.find() ? "「" + name.group(1).strip() + "」 " : "") + kind;
    }

    private static String plainTitle(String source, String title) {
        String plain = "bluearchive-kr".equals(source) ? BA_PREFIX.matcher(title).replaceFirst("")
                : "silverpalace".equals(source) ? SP_PREFIX.matcher(title).replaceFirst("") : "lostark".equals(source) ? LA_BAR.matcher(LA_EXTRA.matcher(title).replaceAll("")).replaceAll(" | ") : title;
        return plain.length() > MAX_TITLE ? plain.substring(0, MAX_TITLE) + "…" : plain;
    }

    /**
     * 채널 "라이브" 탭 페이지(/channel/UC…/streams)의 라이브 (최신 먼저). 유튜브 RSS가 몇 시간씩 404를 줄 때 쓴다.
     * 올린 때는 페이지에 없다: 예정·방송 중인 라이브는 now에서 1초씩 뺀 값으로 순서만 남기고, 끝난 방송(배지가 길이)은
     * UNKNOWN_PUBLISHED로 둔다. 예약 시각은 시간대 없이 "Scheduled for 11/6/26, 3:00 AM"처럼만 있어서 읽지 않는다.
     * 영상을 하나도 못 찾으면(확인 페이지 등) 빈 목록
     */
    static List<YoutubeFeed.Video> streamsPage(String html, Instant now) {
        List<YoutubeFeed.Video> out = new ArrayList<>();
        if (html == null) {
            return out;
        }
        List<Integer> starts = new ArrayList<>();
        Matcher item = LOCKUP.matcher(html);
        while (item.find() && starts.size() < STREAMS_MAX) {
            starts.add(item.start());
        }
        for (int i = 0; i < starts.size(); i++) {
            int end = i + 1 < starts.size() ? starts.get(i + 1) : Math.min(html.length(), starts.get(i) + 40_000);
            String chunk = html.substring(starts.get(i), end);
            Matcher id = CONTENT_ID.matcher(chunk);
            Matcher title = LOCKUP_TITLE.matcher(chunk);
            if (!id.find() || !title.find()) {
                continue;
            }
            String text = unescape(title.group(1));
            if (text == null || out.stream().anyMatch(video -> video.id().equals(id.group(1)))) {
                continue;
            }
            Matcher badge = BADGE.matcher(chunk);
            boolean ended = !badge.find() || DURATION.matcher(badge.group(1)).matches();
            out.add(new YoutubeFeed.Video(id.group(1), text, ended ? UNKNOWN_PUBLISHED : now.minusSeconds(out.size()), false, null));
        }
        return out;
    }

    /** JSON 글 안의 \\u0026, \\" 같은 것을 푼다 */
    private static String unescape(String raw) {
        try {
            return JsonMapper.shared().readValue("\"" + raw + "\"", String.class);
        } catch (JacksonException e) {
            return null;
        }
    }

    /** 영상 페이지에서 방송 시작 시각 (예약 시각, 방송 중·끝난 뒤에는 실제 시작 시각). 없으면 null */
    static Instant startOf(String html) {
        if (html == null) {
            return null;
        }
        Matcher start = START.matcher(html);
        if (start.find()) {
            try {
                return OffsetDateTime.parse(start.group(1)).toInstant();
            } catch (DateTimeException e) {
                // 아래 예약 시각으로
            }
        }
        Matcher scheduled = SCHEDULED.matcher(html);
        return scheduled.find() ? Instant.ofEpochSecond(Long.parseLong(scheduled.group(1))) : null;
    }

    /** 공지에서 찾은 주소가 방송 영상이 아닌지 (없거나 채널 주소면 유튜브 영상 주소로 바꾼다) */
    static boolean needsVideo(String watchUrl) {
        return watchUrl == null || CHANNEL_URL.matcher(watchUrl).matches();
    }
}
