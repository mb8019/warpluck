package io.github.mb8019.warpluck.broadcast;

import java.text.Normalizer;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.web.util.HtmlUtils;

import tools.jackson.databind.JsonNode;

/**
 * 블루 아카이브 일섭 공식 사이트(bluearchive.jp) 공지에서 <b>페스 방송</b>만 고른다.
 * 일섭은 분기마다 "ブルアカらいぶ！ SP"와 미니 방송을 해서 방송이 많으므로, 페스 학생이 공개되는 방송만 본다:
 * <ul>
 * <li>주년 페스: "ブルアカふぇす！～ごー！ごー！！先生♪～ スペシャルステージ Day1生中継" (1월, 날마다 공지 하나)
 * <li>반주년: "ブルーアーカイブ5.5周年生放送 ～…～」配信情報！", "夏のブルアカらいぶ！…SP」配信情報！" (7월)
 * </ul>
 * 공지 목록(api-web.bluearchive.jp)에 본문이 함께 와서 본문의 "▼配信日時 2026年1月17日(土) 10:00～18:00"에서 시작 시각을 읽는다 (일본 시간 = 한국 시간).
 */
final class YostarBroadcasts {

    static final ZoneId JST = ZoneId.of("Asia/Tokyo");
    /** 공지 주소 (공지 번호를 붙인다) */
    static final String NOTICE_URL = "https://bluearchive.jp/news/newsJump/";

    /** 페스·주년 방송 (분기 らいぶ SP, 미니 방송은 빠진다) */
    private static final Pattern FES = Pattern.compile("ふぇす|フェス|fes|周年|あにば|アニバ|anniversary|夏のブルアカらいぶ", Pattern.CASE_INSENSITIVE);
    /** 방송 공지 ("配信開始" 같은 음원·영상 공개는 빠지게 "配信情報·配信決定"만) */
    private static final Pattern BROADCAST = Pattern.compile("生中継|生放送|生配信|配信情報|配信決定|らいぶ");
    private static final Pattern NOT_BROADCAST = Pattern.compile("アンケート|ガイドライン|キャンペーン|ミニゲーム|募集");
    private static final Pattern SCHEDULE = Pattern.compile("配信日時|放送日時|日時");
    private static final Pattern TIME = Pattern.compile(
            "(?:(\\d{4})\\s*年\\s*)?(\\d{1,2})\\s*月\\s*(\\d{1,2})\\s*日\\s*(?:\\([^)]{1,4}\\)\\s*)?(\\d{1,2})\\s*:\\s*(\\d{2})");
    private static final Pattern SUFFIX = Pattern.compile("\\s*(?:配信情報|配信決定|実施決定|のお知らせ)\\s*[！!]?\\s*$");
    private static final Pattern LINE_BREAK = Pattern.compile("<br\\s*/?>|</p>|</div>|</li>|</h\\d>|</tr>|</td>", Pattern.CASE_INSENSITIVE);
    private static final Pattern TAG = Pattern.compile("<[^>]+>");
    private static final Duration BEFORE = Duration.ofDays(1);
    private static final Duration AFTER = Duration.ofDays(60);
    /** 보여 주는 방송 수 */
    static final int KEEP = 4;

    private YostarBroadcasts() {
    }

    /** 페스·주년 방송 공지 제목인지 */
    static boolean isFes(String title) {
        String plain = normalize(title == null ? "" : title);
        return FES.matcher(plain).find() && BROADCAST.matcher(plain).find() && !NOT_BROADCAST.matcher(plain).find();
    }

    /** 공지 목록 답에서 페스 방송 (최근 것부터). 실패한 답이면 null */
    static List<Broadcast> parse(JsonNode body) {
        if (body == null || !body.path("meta").path("ok").asBoolean(false) || !body.path("data").path("rows").isArray()) {
            return null;
        }
        Map<Instant, Broadcast> byTime = new HashMap<>();
        for (JsonNode row : body.path("data").path("rows")) {
            String id = row.path("id").asString("");
            long published = row.path("publishTime").asLong(0);
            // 제목은 summary에 있다 (title은 "お知らせ" 같은 분류)
            String title = row.path("summary").asString("");
            if (!id.matches("\\d{1,8}") || published <= 0 || !isFes(title)) {
                continue;
            }
            Instant postedAt = Instant.ofEpochMilli(published);
            String content = row.path("content").asString("");
            Instant startsAt = startsAt(content, postedAt);
            if (startsAt == null) {
                continue;
            }
            String watch = Links.streams(content).stream().findFirst().orElse(Links.CHANNELS.get("bluearchive-jp"));
            Broadcast broadcast = new Broadcast("bluearchive-jp-" + id, "bluearchive", "jp", cleanTitle(title), startsAt, watch, NOTICE_URL + id,
                    postedAt);
            // 같은 방송을 알린 공지가 둘이면(공개 생방송 실시 결정 → 배신 정보) 나중 공지
            byTime.merge(startsAt, broadcast, (a, b) -> a.postedAt().isAfter(b.postedAt()) ? a : b);
        }
        return byTime.values().stream()
                .sorted(Comparator.comparing(Broadcast::startsAt).reversed())
                .limit(KEEP)
                .toList();
    }

    /** "▼配信日時" 뒤 첫 시각 (없으면 본문 첫 시각). 공지 하루 전부터 60일 뒤까지만 */
    static Instant startsAt(String html, Instant postedAt) {
        String text = flatten(html == null ? "" : html);
        Matcher schedule = SCHEDULE.matcher(text);
        String from = schedule.find() ? text.substring(schedule.start()) : text;
        Matcher time = TIME.matcher(from);
        LocalDate posted = postedAt.atZone(JST).toLocalDate();
        while (time.find()) {
            Instant at = toInstant(time, posted);
            if (at != null && !at.isBefore(postedAt.minus(BEFORE)) && !at.isAfter(postedAt.plus(AFTER))) {
                return at;
            }
        }
        return null;
    }

    private static Instant toInstant(Matcher time, LocalDate posted) {
        try {
            int month = Integer.parseInt(time.group(2));
            int day = Integer.parseInt(time.group(3));
            LocalDate date;
            if (time.group(1) != null) {
                date = LocalDate.of(Integer.parseInt(time.group(1)), month, day);
            } else {
                date = LocalDate.of(posted.getYear(), month, day);
                if (date.isBefore(posted.minusMonths(1))) {
                    date = date.plusYears(1);
                }
            }
            int hour = Integer.parseInt(time.group(4));
            int minute = Integer.parseInt(time.group(5));
            if (hour > 23 || minute > 59) {
                return null;
            }
            return LocalDateTime.of(date, LocalTime.of(hour, minute)).atZone(JST).toInstant();
        } catch (DateTimeException | NumberFormatException e) {
            return null;
        }
    }

    /** "ブルーアーカイブ5.5周年生放送 ～これが本当のごー！ごー！！です♪～" */
    static String cleanTitle(String title) {
        String plain = title.strip();
        String out = SUFFIX.matcher(plain).replaceFirst("").strip();
        if (out.startsWith("「") && out.endsWith("」")) {
            out = out.substring(1, out.length() - 1).strip();
        }
        return out.isEmpty() ? plain : out;
    }

    /** 전각 숫자·괄호·쌍점을 반각으로 ("（日）１５：００" → "(日)15:00") */
    static String normalize(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFKC);
    }

    static String flatten(String html) {
        String text = TAG.matcher(LINE_BREAK.matcher(html).replaceAll("\n")).replaceAll("");
        text = HtmlUtils.htmlUnescape(text);
        return normalize(text).replaceAll("[ \\t\\x0B\\f\\r]+", " ").replaceAll("\\s*\\n\\s*", "\n").strip();
    }
}
