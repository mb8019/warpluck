package io.github.mb8019.warpluck.notify;

import java.text.Normalizer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import tools.jackson.databind.JsonNode;

/**
 * 새 캐릭터 공개 글 고르기: 버전이 시작하거나 끝날 무렵, 다음 버전에 나올 캐릭터를 처음 알리는 공식 글(그림과 한마디)이다.
 * 캐릭터 PV·트레일러·스킬 소개 같은 뒤따르는 글은 고르지 않는다.
 * <ul>
 * <li>원신: HoYoLAB "정보" 글 중 그림 세 장(가로 16:9 한 장, 정사각형 한 장, 세로로 긴 프로필 한 장)으로 된 글.
 * 제목은 "격식 속에 감춘 칼날"처럼 이름이 없어서, 이름은 본문의 "◆ 이름: 다니카"에서 읽는다 (요약에 없으면 글 전체를 받는다)
 * <li>스타레일: "「아하 타임」 | 펄", "「우주 유람 변주」 | 로빈•서머레토"처럼 「버전마다 바뀌는 이름」 | 캐릭터.
 * 콜라보는 "「천외 위성 통신」 | 아스트라 야오" (가끔 | 없이 "「천외 위성 통신」 길가메시")
 * <li>젠레스: "에이전트 파일 | 로빈"
 * <li>명조: HoYoLAB에 없어서, 한국 공식 유튜브의 "〈유니버스 인류 기록: 뒤얽힌 별들〉──루시엘" (쇼츠, 새 영상 목록 RSS)
 * <li>실버 팰리스: 캐릭터를 따로 알리는 글이 없어서, 공식 유튜브(영어)의 캐릭터 PV
 * "Silver Palace | Cinderella Character Trailer - A Fairy Tale Buried Beneath the Ashes". 뒤따르는 "Character Demo"는 고르지 않는다
 * </ul>
 */
final class CharacterReveals {

    /** 스타레일: 「…」 | 이름. | 없이 쓰는 건 콜라보(천외 위성 통신)만 받는다 ("「기연 성혼」 출시 예정!" 같은 글을 거르려고) */
    private static final Pattern STAR_RAIL = Pattern.compile("^「([^」]{1,20})」\\s*(?:\\|\\s*([^|:「」#]{1,20})|\\s+([^|:「」#]{1,20}))$");
    private static final String STAR_RAIL_COLLAB = "천외 위성 통신";
    private static final Pattern ZZZ = Pattern.compile("^에이전트\\s*파일\\s*\\|\\s*([^|「」#]{1,20})$");
    private static final Pattern GENSHIN_NAME = Pattern.compile("◆\\s*이름\\s*[:：]\\s*([^◆\\n]{1,20})");
    private static final Pattern WUWA = Pattern.compile("뒤얽힌\\s*별들\\s*〉\\s*(?:공명자\\s*화면\\s*)?(?:─+|—+|\\||-|:)?\\s*([^#|]{1,20}?)\\s*(?:#|$)");
    /** 실버 팰리스: "Silver Palace | 이름 Character Trailer - 부제" (group 1 이름, group 2 부제) */
    private static final Pattern SILVER_PALACE = Pattern.compile(
            "^\\s*Silver\\s*Palace\\s*\\|\\s*([^|#]{1,30}?)\\s+Character\\s+Trailer\\b\\s*(?:[-–—:|]\\s*)?([^#]{0,120}?)\\s*(?:#|$)", Pattern.CASE_INSENSITIVE);
    /** 캐릭터 이름이 아닌 말 ("Silver Palace | New Character Trailer - …" 같은 제목을 거른다) */
    private static final Pattern NOT_A_NAME = Pattern.compile("(?:new|official|launch|all)(?:\\s.*)?", Pattern.CASE_INSENSITIVE);
    private static final Pattern QUOTE = Pattern.compile("「[^」]{2,300}」|\"[^\"]{2,300}\"|“[^”]{2,300}”");
    private static final Pattern HOYOLAB_IMAGE = Pattern.compile("https://[a-z0-9.-]+\\.hoyolab\\.com/[^\\s\"<>]+");
    private static final Pattern POST_ID = Pattern.compile("\\d{1,15}");
    static final int MAX_QUOTE = 200;

    private CharacterReveals() {
    }

    /**
     * 새 캐릭터 공개 글 하나
     *
     * @param game     게임 (genshin, starrail, zzz, wuwa, silverpalace)
     * @param id       글 번호 (HoYoLAB 글 번호, 유튜브 영상 번호)
     * @param title    글 제목
     * @param name     캐릭터 이름 (원신은 요약에 없으면 null: 글 전체에서 다시 찾는다)
     * @param quote    캐릭터 한마디 (없으면 빈 글)
     * @param image    캐릭터 그림 (없으면 null)
     * @param url      글 주소
     * @param postedAt 올라온 때
     */
    record Reveal(String game, String id, String title, String name, String quote, String image, String url, Instant postedAt) {

        /** 알린 것을 기억하는 열쇠 (40자 안) */
        String key() {
            return game + ":" + id;
        }

        /** 같은 캐릭터를 두 번 알리지 않는 열쇠 (같은 공개 글이 일반 영상과 쇼츠로 같이 올라오는 등) */
        String nameKey() {
            if (name == null) {
                return null;
            }
            // DB 칸이 40자라 넘치면 자른다 (줄임표를 붙이면 41자가 된다)
            String key = game + ":name:" + name;
            return key.length() > 40 ? key.substring(0, 40) : key;
        }

        Reveal withName(String newName) {
            return new Reveal(game, id, title, newName, quote, image, url, postedAt);
        }
    }

    /** HoYoLAB getNewsList(정보) 답에서 새 캐릭터 공개 글. 모양이 다르거나 실패한 답이면 null */
    static List<Reveal> hoyolab(String game, JsonNode body) {
        if (body == null || body.path("retcode").asInt(-1) != 0 || !body.path("data").path("list").isArray()) {
            return null;
        }
        List<Reveal> out = new ArrayList<>();
        for (JsonNode item : body.path("data").path("list")) {
            JsonNode post = item.path("post");
            String id = post.path("post_id").asString("");
            long created = post.path("created_at").asLong(0);
            String title = post.path("subject").asString("").strip();
            String desc = post.path("desc").asString("");
            if (!POST_ID.matcher(id).matches() || created <= 0 || title.isEmpty()) {
                continue;
            }
            String name = switch (game) {
                case "starrail" -> starRailName(title);
                case "zzz" -> zzzName(title);
                case "genshin" -> genshinReveal(item.path("image_list"), desc) ? genshinName(desc) : "";
                default -> "";
            };
            // 공개 글이 아니면 ""
            if ("".equals(name)) {
                continue;
            }
            String image = image(item);
            if (image == null) {
                continue;
            }
            out.add(new Reveal(game, id, title, name, quote(desc), image, "https://www.hoyolab.com/article/" + id, Instant.ofEpochSecond(created)));
        }
        return out;
    }

    /** 스타레일 공개 글이면 이름, 아니면 "" */
    static String starRailName(String title) {
        Matcher m = STAR_RAIL.matcher(title.strip());
        if (!m.matches()) {
            return "";
        }
        if (m.group(2) != null) {
            return clean(m.group(2));
        }
        return STAR_RAIL_COLLAB.equals(m.group(1).strip()) ? clean(m.group(3)) : "";
    }

    /** 젠레스 공개 글이면 이름, 아니면 "" */
    static String zzzName(String title) {
        Matcher m = ZZZ.matcher(title.strip());
        return m.matches() ? clean(m.group(1)) : "";
    }

    /**
     * 원신 공개 글인지: 요약에 "◆ 이름:"이 있거나, 그림이 가로 16:9 → 정사각형 → 세로로 긴 프로필 세 장이다
     * (캐릭터 트레일러·스킬 쇼케이스·이벤트 글은 그림이 한 장이거나 모양이 다르다)
     */
    static boolean genshinReveal(JsonNode images, String desc) {
        if (GENSHIN_NAME.matcher(desc == null ? "" : desc).find()) {
            return true;
        }
        if (images == null || !images.isArray() || images.size() != 3) {
            return false;
        }
        double wide = ratio(images.get(0));
        double square = ratio(images.get(1));
        double tall = ratio(images.get(2));
        return wide > 1.6 && wide < 1.9 && square > 0.9 && square < 1.1 && tall > 0 && tall < 0.5;
    }

    /** 원신 이름: 요약(또는 글 본문)의 "◆ 이름: 다니카". 없으면 null */
    static String genshinName(String text) {
        if (text == null) {
            return null;
        }
        Matcher m = GENSHIN_NAME.matcher(text.replaceAll("<[^>]+>", "\n"));
        if (!m.find()) {
            return null;
        }
        String name = clean(m.group(1));
        return name.isEmpty() ? null : name;
    }

    /** getPostFull 답의 본문에서 원신 이름. 없으면 null */
    static String genshinNameFromPost(JsonNode body) {
        if (body == null || body.path("retcode").asInt(-1) != 0) {
            return null;
        }
        JsonNode post = body.path("data").path("post").path("post");
        String name = genshinName(post.path("content").asString(""));
        return name != null ? name : genshinName(post.path("desc").asString(""));
    }

    /** 명조 한국 공식 유튜브 영상이 새 캐릭터 공개(뒤얽힌 별들)면 공개 글, 아니면 null */
    static Reveal youtube(YoutubeFeed.Video video) {
        if (video == null || video.title() == null) {
            return null;
        }
        Matcher m = WUWA.matcher(video.title());
        if (!m.find()) {
            return null;
        }
        String name = clean(m.group(1));
        if (name.isEmpty()) {
            return null;
        }
        String description = video.description() == null ? "" : video.description();
        String firstLine = description.strip().lines().findFirst().orElse("");
        Matcher quote = QUOTE.matcher(firstLine);
        String line = quote.find() ? firstLine.substring(quote.start()) : firstLine;
        String title = clean(video.title().replaceAll("\\s*#\\S+", ""));
        return new Reveal("wuwa", video.id(), title, name, cut(line.strip(), MAX_QUOTE), video.thumbnail(), video.url(), video.published());
    }

    /** 실버 팰리스 공식 유튜브 영상이 캐릭터 PV면 공개 글(한마디 자리에는 영상의 부제), 아니면 null */
    static Reveal silverPalace(YoutubeFeed.Video video) {
        if (video == null || video.title() == null || video.shorts()) {
            return null;
        }
        // 전각 글자(｜, －)를 반각으로 맞춰서 고른다
        Matcher m = SILVER_PALACE.matcher(Normalizer.normalize(video.title(), Normalizer.Form.NFKC));
        if (!m.find()) {
            return null;
        }
        String name = clean(m.group(1));
        if (name.isEmpty() || NOT_A_NAME.matcher(name).matches()) {
            return null;
        }
        String subtitle = m.group(2) == null ? "" : clean(m.group(2));
        String title = clean(video.title().replaceAll("\\s*#\\S+", ""));
        return new Reveal("silverpalace", video.id(), title, name, cut(subtitle, MAX_QUOTE), video.thumbnail(), video.url(), video.published());
    }

    /** 캐릭터 한마디: 요약의 첫 「…」(없으면 요약 앞부분) */
    static String quote(String desc) {
        String text = desc == null ? "" : desc.replaceAll("\\s+", " ").strip();
        Matcher m = QUOTE.matcher(text);
        return cut(m.find() ? m.group() : text, MAX_QUOTE);
    }

    /** 가로로 넓은 표지 그림이 있으면 그것(젠레스 프로필은 세로로 아주 길다), 없으면 첫 그림 */
    private static String image(JsonNode item) {
        for (String field : new String[] {"cover_list", "image_list"}) {
            JsonNode first = item.path(field).path(0);
            String url = first.path("url").asString("");
            if (HOYOLAB_IMAGE.matcher(url).matches() && ("image_list".equals(field) || ratio(first) >= 1)) {
                return url;
            }
        }
        return null;
    }

    private static double ratio(JsonNode image) {
        double width = image.path("width").asDouble(0);
        double height = image.path("height").asDouble(0);
        return width > 0 && height > 0 ? width / height : 0;
    }

    private static String clean(String text) {
        return text == null ? "" : text.replaceAll("\\s+", " ").strip();
    }

    static String cut(String text, int max) {
        return text.length() > max ? text.substring(0, max) + "…" : text;
    }
}
