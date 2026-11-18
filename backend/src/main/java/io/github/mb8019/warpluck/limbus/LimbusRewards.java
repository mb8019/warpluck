package io.github.mb8019.warpluck.limbus;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import tools.jackson.databind.JsonNode;

/**
 * 림버스 컴퍼니 스팀 공지(한국어판)에서 게임 내 우편으로 주는 보상을 읽는다. 공지에는 이렇게 적혀 있다:
 * <pre>
 * [제10회 발푸르기스의 밤 인격 상향 조정 및 전투 기획에 대한 사과 보상]
 * - 보상 내역 : 광기 x 1300
 * - 지급 대상 : 2026년 11월 26일 10:00 이전에 게임 계정을 생성한 모든 유저
 * - 일시 : 2026년 11/12 (목) 23:00 (KST) 이후
 * - 계정당 1회 수령 가능
 *
 * 2026년 11/26 (목) 10:00 (KST)까지 게임 내 우편을 통해 점검 보상을 획득하실 수 있습니다. (우편 수령 기한 : 7일)
 * </pre>
 * 접속하면 바로 주는 기념 보상은 우편 문장 대신 받을 수 있는 기간을 적는다:
 * <pre>
 * [Project Moon 10주년 기념 보상]
 * - 보상 내역 : 광기 x 1300, 3성 인격 출현 추출 티켓 x 1
 * - 수령 기간 : 2026년 11월 19일 (목) 정기 업데이트 이후 ~ 2026년 12월 17일(목) 10:00(KST)
 * </pre>
 * 받을 수 있는 기한("…까지 게임 내 우편"이나 "수령 기간 : … ~ …")이 적힌 것만 보상으로 본다 (특정 구매자에게 주는 차액이나
 * 사용한 광기 환불처럼 "보상 내역"과 기한이 없는 안내는 빼진다). 시작 날짜에 시각이 없으면 그날 0시로 둔다.
 */
final class LimbusRewards {

    /** "- 보상 내역 : 광기 x 1300" */
    private static final Pattern ITEMS = Pattern.compile("^[-·•▶\\s]*보상\\s*내역\\s*[:：]\\s*(\\S.{0,199})$");
    /** "- 지급 대상 : …", "보상 지급 대상 : …" */
    private static final Pattern TARGET = Pattern.compile("^[-·•▶\\s]*(?:보상\\s*)?지급\\s*대상\\s*[:：]\\s*(\\S.{0,199})$");
    /** "- 일시 : 2026년 11/12 (목) 23:00 (KST) 이후", "일시 : 2026.03.16 (KST) 22:00 이후 수령 가능" */
    private static final Pattern FROM = Pattern.compile("^[-·•▶\\s]*(?:지급\\s*)?일시\\s*[:：]\\s*(.{1,80}?)\\s*이후");
    /** "2026년 11/26 (목) 10:00 (KST)까지 게임 내 우편을 통해 …" */
    private static final Pattern UNTIL = Pattern.compile("^[-·•▶\\s]*(.{1,60}?)\\s*까지\\s*(?:게임\\s*내\\s*)?우편");
    /** "- 수령 기간 : 2026년 11월 19일 (목) 정기 업데이트 이후 ~ 2026년 12월 17일(목) 10:00(KST)" (물결 앞은 시작, 뒤는 끝) */
    private static final Pattern PERIOD = Pattern.compile("^[-·•▶\\s]*(?:보상\\s*)?(?:수령|지급)\\s*(?:기간|기한)\\s*[:：]\\s*(\\S.{0,159})$");
    /** 보상 이름 "[… 보상]" */
    private static final Pattern HEADING = Pattern.compile("^\\[([^\\[\\]]{2,80})\\]$");
    /** 날짜: "2026년 11/26", "2026년 11월 26일", "2026.03.16", "2026 3월 12일" */
    private static final Pattern DATE = Pattern.compile("(\\d{4})\\s*(?:년\\s*|[.\\-]\\s*|\\s+)(\\d{1,2})\\s*(?:/|월\\s*|[.\\-]\\s*)(\\d{1,2})\\s*일?");
    private static final Pattern TIME = Pattern.compile("(\\d{1,2}):(\\d{2})");
    /** "광기 x 1,300" → 이름과 수량 */
    private static final Pattern ITEM = Pattern.compile("([^,/]+?)\\s*[x×X]\\s*([\\d,]{1,9})");
    private static final Pattern BBCODE = Pattern.compile("\\[/?(?:b|i|u|h\\d|p|list|olist|\\*|hr|url|img|table|tr|td|th|quote|code|strike|spoiler|previewyoutube)(?:=[^\\]]*)?\\]",
            Pattern.CASE_INSENSITIVE);
    /** 한 보상의 줄을 찾는 범위 (보상 내역 다음 줄부터) */
    private static final int BLOCK_LINES = 8;

    private LimbusRewards() {
    }

    /**
     * 우편 보상 하나
     *
     * @param id         공지 번호#순서 (알림을 한 번만 보내는 데 쓴다)
     * @param name       보상 이름 (예: "… 사과 보상", 공지에 없으면 null)
     * @param items      보상 ("광기 ×1,300")
     * @param target     지급 대상 (없으면 null)
     * @param from       받을 수 있게 되는 때 (없으면 null)
     * @param until      우편으로 받을 수 있는 마지막 때
     * @param notice     공지 제목
     * @param url        공지 주소
     * @param postedAt   공지가 올라온 때
     */
    record Reward(String id, String name, String items, String target, Instant from, Instant until, String notice, String url,
            Instant postedAt) {
    }

    /** 스팀 이벤트 목록(ajaxgetpartnereventspageable)의 공지들에서 보상을 모두 읽는다 (공지 순서대로) */
    static List<Reward> parse(JsonNode response, int appId) {
        List<Reward> out = new ArrayList<>();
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
            out.addAll(rewards(gid, title, posted > 0 ? Instant.ofEpochSecond(posted) : null, body.path("body").asString(""), appId));
        }
        return out;
    }

    /** 공지 하나의 보상 (받을 기한이 있는 것만) */
    static List<Reward> rewards(String gid, String title, Instant postedAt, String body, int appId) {
        List<String> lines = lines(body);
        List<Reward> out = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            Matcher items = ITEMS.matcher(lines.get(i));
            if (!items.matches()) {
                continue;
            }
            String target = null;
            Instant from = null;
            Instant until = null;
            for (int j = i + 1; j < Math.min(lines.size(), i + 1 + BLOCK_LINES); j++) {
                String line = lines.get(j);
                if (ITEMS.matcher(line).matches() || HEADING.matcher(line).matches()) {
                    break;
                }
                Matcher m;
                if (target == null && (m = TARGET.matcher(line)).matches()) {
                    target = m.group(1).strip();
                } else if (from == null && (m = FROM.matcher(line)).find()) {
                    from = when(m.group(1));
                } else if (until == null && (m = UNTIL.matcher(line)).find()) {
                    until = when(m.group(1));
                } else if (until == null && (m = PERIOD.matcher(line)).matches()) {
                    String period = m.group(1);
                    int tilde = Math.max(period.lastIndexOf('~'), period.lastIndexOf('～'));
                    if (tilde < 0) {
                        until = when(period);
                    } else {
                        Instant start = when(period.substring(0, tilde));
                        if (from == null) {
                            from = start;
                        }
                        until = when(period.substring(tilde + 1));
                    }
                }
            }
            if (until == null) {
                continue;
            }
            String name = null;
            for (int j = i - 1; j >= Math.max(0, i - 2); j--) {
                Matcher heading = HEADING.matcher(lines.get(j));
                if (heading.matches()) {
                    name = heading.group(1).strip();
                    break;
                }
            }
            out.add(new Reward(gid + "#" + out.size(), name, items(items.group(1)), target, from, until, title, url(appId, gid), postedAt));
        }
        return out;
    }

    /** "광기 x 1300" → "광기 ×1,300" (여러 개면 " · "로 잇는다). 모양을 모르면 적힌 그대로 */
    static String items(String text) {
        String value = text.strip();
        List<String> out = new ArrayList<>();
        Matcher item = ITEM.matcher(value);
        while (item.find()) {
            String digits = item.group(2).replace(",", "");
            if (digits.isEmpty() || digits.length() > 7) {
                continue;
            }
            out.add(item.group(1).strip() + " ×" + String.format("%,d", Long.parseLong(digits)));
        }
        return out.isEmpty() ? value : String.join(" · ", out);
    }

    /** 한국 시간 날짜·시각 ("2026년 11/26 (목) 10:00 (KST)", "2026.03.16 (KST) 22:00"). 시각이 없으면 그날 0시, 모르면 null */
    static Instant when(String text) {
        if (text == null) {
            return null;
        }
        Matcher date = DATE.matcher(text);
        if (!date.find()) {
            return null;
        }
        Matcher time = TIME.matcher(text);
        boolean hasTime = time.find(date.end());
        try {
            LocalDateTime local = LocalDateTime.of(Integer.parseInt(date.group(1)), Integer.parseInt(date.group(2)), Integer.parseInt(date.group(3)),
                    hasTime ? Integer.parseInt(time.group(1)) : 0, hasTime ? Integer.parseInt(time.group(2)) : 0);
            return local.atZone(VideoSchedule.KST).toInstant();
        } catch (DateTimeException | NumberFormatException e) {
            return null;
        }
    }

    /** 공지 본문(스팀 BBCode)을 줄로 (꾸밈 태그는 빼고, 빈 줄도 뺀다) */
    static List<String> lines(String body) {
        if (body == null) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (String line : BBCODE.matcher(body).replaceAll("").split("\\r?\\n")) {
            String value = line.replaceAll("[\\s\\u00a0]+", " ").strip();
            if (!value.isEmpty()) {
                out.add(value);
            }
        }
        return out;
    }

    /** 스팀 공지 주소 (이벤트 번호로 열면 한국어 제목·본문이 보인다) */
    static String url(int appId, String gid) {
        return "https://store.steampowered.com/news/app/" + appId + "/view/" + gid + "?l=koreana";
    }
}
