package io.github.mb8019.warpluck.eternalreturn;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import tools.jackson.databind.JsonNode;

/**
 * 이터널 리턴 스팀 공지(한국어판, ajaxgetpartnereventspageable의 events). 쿠폰과 특별방송이 같이 쓴다.
 * 본문은 스팀 BBCode라서 문단 태그는 줄바꿈으로, 꾸밈 태그는 지우고 읽는다.
 */
public final class EternalReturnNotices {

    /** 문단을 나누는 태그 ([p], [h3], [list], [*], [img] …) */
    private static final Pattern BLOCK = Pattern.compile(
            "\\[/?(?:p|h\\d|list|olist|\\*|hr|img|table|tr|td|th|quote|code|previewyoutube|carousel|video)(?:[ =][^\\]]*)?\\]", Pattern.CASE_INSENSITIVE);
    /** 글자 꾸밈 태그 ([b], [i], [u], [url=…] …) */
    private static final Pattern INLINE = Pattern.compile("\\[/?(?:b|i|u|s|c|strike|spoiler|noparse|url|emoticon)(?:[ =][^\\]]*)?\\]", Pattern.CASE_INSENSITIVE);
    /** [url=…]의 주소 */
    private static final Pattern URL = Pattern.compile("\\[url=\"?(https://[^\\]\\s\"]{1,300})\"?\\]", Pattern.CASE_INSENSITIVE);

    private EternalReturnNotices() {
    }

    /**
     * 공지 하나
     *
     * @param gid      스팀 이벤트 번호 (공지 주소에 쓴다)
     * @param title    제목
     * @param postedAt 올린 때 (모르면 null)
     * @param lines    본문 줄 (빈 줄은 뺀다)
     * @param links    본문의 링크 주소 (나온 순서대로)
     * @param url      스팀 공지 주소 (한국어로 열린다)
     */
    public record Notice(String gid, String title, Instant postedAt, List<String> lines, List<String> links, String url) {
    }

    /** 이벤트 목록에서 공지들 (최신 먼저, 목록 순서 그대로). 모양이 이상한 항목은 뺀다 */
    public static List<Notice> parse(JsonNode response, int appId) {
        List<Notice> out = new ArrayList<>();
        if (response == null || !response.path("events").isArray()) {
            return out;
        }
        for (JsonNode event : response.path("events")) {
            String gid = event.path("gid").asString("");
            JsonNode body = event.path("announcement_body");
            if (!gid.matches("\\d{1,25}") || !body.path("body").isString()) {
                continue;
            }
            String title = body.path("headline").asString(event.path("event_name").asString("")).strip();
            long posted = body.path("posttime").asLong(event.path("rtime32_start_time").asLong(0));
            String text = body.path("body").asString("");
            out.add(new Notice(gid, title, posted > 0 ? Instant.ofEpochSecond(posted) : null, lines(text), links(text), url(appId, gid)));
        }
        return out;
    }

    /** 본문을 줄로 (BBCode는 빼고, 스팀이 붙인 "\[" 같은 탈출 문자는 풀고, 빈 줄은 뺀다) */
    public static List<String> lines(String body) {
        if (body == null) {
            return List.of();
        }
        String text = INLINE.matcher(BLOCK.matcher(body).replaceAll("\n")).replaceAll("");
        text = text.replace("\\[", "[").replace("\\]", "]").replace("&nbsp;", " ").replace("&amp;", "&");
        List<String> out = new ArrayList<>();
        for (String line : text.split("\\r?\\n")) {
            String value = line.replaceAll("[\\s\\u00a0]+", " ").strip();
            if (!value.isEmpty()) {
                out.add(value);
            }
        }
        return out;
    }

    /** 본문의 [url=…] 주소 */
    static List<String> links(String body) {
        List<String> out = new ArrayList<>();
        if (body == null) {
            return out;
        }
        var matcher = URL.matcher(body);
        while (matcher.find()) {
            out.add(matcher.group(1));
        }
        return out;
    }

    /** 스팀 공지 주소 (이벤트 번호로 열면 한국어 제목·본문이 보인다) */
    public static String url(int appId, String gid) {
        return "https://store.steampowered.com/news/app/" + appId + "/view/" + gid + "?l=koreana";
    }
}
