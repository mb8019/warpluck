package io.github.mb8019.warpluck.broadcast;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 공지에 적힌 방송 주소를 고른다. 알아보는 곳(유튜브·트위치·HoYoverse 단축 주소)만 받아서 정해진 모양으로 다시 쓴다
 * (공지에 아무 주소나 있어도 그대로 화면·디스코드에 내보내지 않는다).
 */
final class Links {

    /** 공식 유튜브 채널 (공지에 방송 주소가 없을 때) */
    static final Map<String, String> CHANNELS = Map.of(
            "genshin", "https://www.youtube.com/@GenshinImpact_KR",
            "starrail", "https://www.youtube.com/@HonkaiStarRail_KR",
            "zzz", "https://www.youtube.com/@ZZZ_KO",
            "bluearchive-kr", "https://www.youtube.com/@bluearchive_kr",
            "bluearchive-jp", "https://www.youtube.com/@bluearchive_jp",
            "eternalreturn", "https://www.youtube.com/@EternalReturnKR",
            "maplestory", "https://www.youtube.com/@MapleStoryKR",
            "silverpalace", "https://www.youtube.com/@SilverPalace-Official",
            "lostark", "https://www.youtube.com/@LOSTARK_KR");

    private static final Pattern URL = Pattern.compile("https?://[^\\s\"'<>\\\\)\\]]+");
    private static final Pattern STREAM = Pattern.compile(
            "https?://(?:www\\.|m\\.)?youtube\\.com/(?:live/|watch\\?(?:[^#\\s]*&)?v=)([A-Za-z0-9_-]{11})(?![A-Za-z0-9_-]).*");
    private static final Pattern SHORT_STREAM = Pattern.compile("https?://youtu\\.be/([A-Za-z0-9_-]{11})(?![A-Za-z0-9_-]).*");
    private static final Pattern HOYO_LINK = Pattern.compile("https?://hoyo\\.link/([A-Za-z0-9]{4,20})(?![A-Za-z0-9]).*");
    private static final Pattern CHANNEL = Pattern.compile("https?://(?:www\\.|m\\.)?youtube\\.com/@([A-Za-z0-9_.-]{3,40})(?:[/?#].*)?");
    private static final Pattern TWITCH = Pattern.compile("https?://(?:www\\.)?twitch\\.tv/([A-Za-z0-9_]{3,25})(?:[/?#].*)?");

    private Links() {
    }

    /** 고른 주소와 우선순위 (작을수록 먼저: 방송 영상 → HoYoverse 단축 주소 → 유튜브 채널 → 트위치) */
    private record Link(String url, int rank) {
    }

    private static Link classify(String raw) {
        String url = raw.replace("&amp;", "&");
        Matcher matcher;
        if ((matcher = STREAM.matcher(url)).matches()) {
            return new Link((url.contains("/live/") ? "https://www.youtube.com/live/" : "https://www.youtube.com/watch?v=") + matcher.group(1), 0);
        }
        if ((matcher = SHORT_STREAM.matcher(url)).matches()) {
            return new Link("https://youtu.be/" + matcher.group(1), 0);
        }
        if ((matcher = HOYO_LINK.matcher(url)).matches()) {
            return new Link("https://hoyo.link/" + matcher.group(1), 1);
        }
        if ((matcher = CHANNEL.matcher(url)).matches()) {
            return new Link("https://www.youtube.com/@" + matcher.group(1), 2);
        }
        if ((matcher = TWITCH.matcher(url)).matches()) {
            return new Link("https://www.twitch.tv/" + matcher.group(1), 3);
        }
        return null;
    }

    private static List<Link> links(String text) {
        List<Link> out = new ArrayList<>();
        if (text == null) {
            return out;
        }
        Set<String> seen = new LinkedHashSet<>();
        Matcher matcher = URL.matcher(text);
        while (matcher.find()) {
            Link link = classify(matcher.group());
            if (link != null && seen.add(link.url())) {
                out.add(link);
            }
        }
        return out;
    }

    /** 가장 알맞은 방송 주소 (없으면 null) */
    static String best(String text) {
        return links(text).stream().min(Comparator.comparingInt(Link::rank)).map(Link::url).orElse(null);
    }

    /** 방송 영상 주소들 (나오는 순서대로) */
    static List<String> streams(String text) {
        return links(text).stream().filter(link -> link.rank() == 0).map(Link::url).toList();
    }

    /** 유튜브 채널 주소 (처음 나오는 것, 없으면 null) */
    static String channel(String text) {
        return links(text).stream().filter(link -> link.rank() == 2).map(Link::url).findFirst().orElse(null);
    }
}
