package io.github.mb8019.warpluck.broadcast;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import tools.jackson.databind.JsonNode;

/**
 * HoYoLAB 공식 소식(한국어, "정보" 탭)에서 버전 특별방송 공지를 고른다.
 * <ul>
 * <li>원신 "원신 | 7.2 버전 특별 방송 예고" (가끔 "특별 방송 일정 연기 안내")
 * <li>스타레일 "〈붕괴: 스타레일〉 4.7 버전 「…」 프리뷰 스페셜 프로그램" (끝난 뒤의 "4.7 프리뷰 스페셜 프로그램 정보"는 뺀다)
 * <li>젠레스 "〈젠레스 존 제로〉 3.3 버전 「…」 특별 방송 예고"와 "… - 방송까지 앞으로 1시간!" (끝난 뒤의 "특별 방송 | 정보 일람"은 뺀다)
 * </ul>
 * 버전마다 하나로 합친다: 시각을 적은 공지 중 가장 나중 것을 쓰고, 가장 나중 공지가 시각 없는 연기 안내면 시각을 모르는 것으로 둔다.
 */
final class HoyolabNews {

    /** 버전 이름 「…」과 게임 이름 〈…〉 같은 괄호 안 글은 거르기 전에 뺀다 (이름에 "정보" 같은 말이 들어 있어도 빠지지 않게) */
    private static final Pattern BRACKETED = Pattern.compile("「[^」]*」|『[^』]*』|〈[^〉]*〉|《[^》]*》|<[^>]*>");
    private static final Pattern KIND = Pattern.compile("특별\\s*방송|스페셜\\s*프로그램|특별\\s*생방송");
    private static final Pattern NOT_PREVIEW = Pattern.compile("정보|일람|다시\\s*보기|당첨|리딤|코드|창작|경기|이벤트|요약");
    private static final Pattern VERSION = Pattern.compile("(\\d{1,2}\\.\\d{1,2})\\s*버전");
    private static final Pattern NAME = Pattern.compile("「([^」]{1,40})」");
    private static final Pattern HOURS_LEFT = Pattern.compile("앞으로\\s*(\\d{1,2})\\s*시간");
    private static final Pattern POSTPONED = Pattern.compile("연기|변경");
    /** 공지에 적힌 시각은 공지 하루 전부터 45일 뒤까지만 방송 시각으로 본다 */
    private static final Duration BEFORE = Duration.ofDays(1);
    private static final Duration AFTER = Duration.ofDays(45);
    /** 게임마다 보여 주는 방송 수 */
    static final int KEEP = 4;

    private HoyolabNews() {
    }

    /** 소식 한 편 */
    record Post(String postId, String subject, String desc, Instant postedAt) {
    }

    /** 방송 공지 한 편에서 읽은 것 */
    private record Candidate(Post post, String version, Instant startsAt, boolean explicit, boolean postponed) {
    }

    /** getNewsList 답에서 소식 목록. 모양이 다르거나 실패한 답이면 null */
    static List<Post> posts(JsonNode body) {
        if (body == null || body.path("retcode").asInt(-1) != 0 || !body.path("data").path("list").isArray()) {
            return null;
        }
        List<Post> out = new ArrayList<>();
        for (JsonNode item : body.path("data").path("list")) {
            JsonNode post = item.path("post");
            String id = post.path("post_id").asString("");
            long created = post.path("created_at").asLong(0);
            if (!id.matches("\\d{1,15}") || created <= 0) {
                continue;
            }
            out.add(new Post(id, post.path("subject").asString("").strip(), post.path("desc").asString(""), Instant.ofEpochSecond(created)));
        }
        return out;
    }

    /** 다음 쪽을 받을 때 넘길 값 (마지막 쪽이면 null) */
    static String nextPage(JsonNode body) {
        JsonNode data = body.path("data");
        if (data.path("is_last").asBoolean(true)) {
            return null;
        }
        String last = data.path("last_id").asString("");
        return last.matches("\\d{1,10}") ? last : null;
    }

    /** 방송 공지만 골라 버전마다 하나로 합친다 (최근 것부터, 최대 KEEP개). 보러 가는 주소는 비워 둔다 */
    static List<Broadcast> broadcasts(String game, List<Post> posts) {
        Map<String, List<Candidate>> byVersion = new LinkedHashMap<>();
        for (Post post : posts) {
            Candidate candidate = candidate(post);
            if (candidate != null) {
                byVersion.computeIfAbsent(candidate.version(), key -> new ArrayList<>()).add(candidate);
            }
        }
        List<Broadcast> out = new ArrayList<>();
        for (Map.Entry<String, List<Candidate>> entry : byVersion.entrySet()) {
            List<Candidate> candidates = entry.getValue().stream().sorted(Comparator.comparing(c -> c.post().postedAt())).toList();
            Candidate latest = candidates.getLast();
            Candidate chosen = latest.postponed() && latest.startsAt() == null ? latest
                    : candidates.stream().filter(Candidate::explicit).reduce((a, b) -> b).orElse(latest);
            // 이름은 이름이 적힌 공지에서 (연기 안내에는 「…」이 없기도 하다)
            String name = candidates.reversed().stream().map(c -> name(c.post().subject())).filter(n -> n != null).findFirst().orElse(null);
            out.add(new Broadcast(game + "-" + entry.getKey(), game, null, title(entry.getKey(), name, chosen.post().subject()),
                    chosen.startsAt(), null, "https://www.hoyolab.com/article/" + chosen.post().postId(), chosen.post().postedAt()));
        }
        return out.stream()
                .sorted(Comparator.comparing(Broadcast::postedAt).reversed())
                .limit(KEEP)
                .toList();
    }

    private static Candidate candidate(Post post) {
        String plain = BRACKETED.matcher(post.subject()).replaceAll(" ");
        if (!KIND.matcher(plain).find() || NOT_PREVIEW.matcher(plain).find()) {
            return null;
        }
        Matcher version = VERSION.matcher(plain);
        if (!version.find()) {
            return null;
        }
        boolean postponed = POSTPONED.matcher(plain).find();
        Instant startsAt = time(post, postponed);
        boolean explicit = startsAt != null;
        if (startsAt == null) {
            // "방송까지 앞으로 1시간!": 올린 시각(5분 단위로 맞춘 것) + 1시간
            Matcher hours = HOURS_LEFT.matcher(plain);
            if (hours.find()) {
                Instant rounded = Instant.ofEpochSecond(Math.round(post.postedAt().getEpochSecond() / 300.0) * 300);
                startsAt = rounded.plus(Long.parseLong(hours.group(1)), ChronoUnit.HOURS);
            }
        }
        return new Candidate(post, version.group(1), startsAt, explicit, postponed);
    }

    /** 공지 요약에 적힌 방송 시각. 연기 안내는 바뀐 시각(나중에 적힌 것)을 쓴다 */
    private static Instant time(Post post, boolean postponed) {
        List<KoreanTime.Found> found = KoreanTime.all(post.desc(), post.postedAt(), 4).stream()
                .filter(f -> !f.at().isBefore(post.postedAt().minus(BEFORE)) && !f.at().isAfter(post.postedAt().plus(AFTER)))
                .toList();
        if (found.isEmpty()) {
            return null;
        }
        return (postponed ? found.getLast() : found.getFirst()).at();
    }

    private static String name(String subject) {
        Matcher matcher = NAME.matcher(subject);
        return matcher.find() ? matcher.group(1).strip() : null;
    }

    /** "4.7 버전 「지금, 뭇별을 웃음으로」 프리뷰 스페셜 프로그램", "7.2 버전 특별 방송" */
    private static String title(String version, String name, String subject) {
        String kind = subject.contains("스페셜 프로그램") ? "프리뷰 스페셜 프로그램" : "특별 방송";
        return version + " 버전 " + (name == null ? "" : "「" + name + "」 ") + kind;
    }

    /** getPostFull 답의 본문(structured_content, content)에서 방송 주소. 못 찾으면 null */
    static String watchUrl(JsonNode full) {
        if (full == null || full.path("retcode").asInt(-1) != 0) {
            return null;
        }
        JsonNode post = full.path("data").path("post").path("post");
        return Links.best(post.path("structured_content").asString("") + "\n" + post.path("content").asString(""));
    }

    /** getPostFull 답이 제대로 왔는지 (주소가 없어도 다시 묻지 않게) */
    static boolean isPost(JsonNode full) {
        return full != null && full.path("retcode").asInt(-1) == 0 && full.path("data").path("post").path("post").isObject();
    }
}
