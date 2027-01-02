package io.github.mb8019.warpluck.trickcal;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.mb8019.warpluck.broadcast.YoutubePosts;

/**
 * 트릭컬 공식 유튜브 게시물에서 쿠폰을 읽는다. 글의 모양:
 *
 * <pre>
 * [쿠폰] 새해맞이 준비 쿠폰 안내(~1월 14일 10시59분)
 * …
 * 🖍️쿠폰코드 : NEWYEARGIFT
 * 🎁쿠폰 보상
 * - 엘리프 2,027개
 * 🔎쿠폰 입력 방법
 * http://…
 * </pre>
 *
 * 기한에는 해가 없어서 올라온 때와 가장 가까운 해로 본다. 시각은 한국 시간이다. 코드는 대소문자를 가려서 적힌 그대로 둔다
 */
final class TrickcalCoupons {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final int MAX_REWARDS = 20;
    private static final int MAX_REWARD_LENGTH = 80;
    /** 기한이 적히지 않은 쿠폰은 올라온 지 이만큼까지만 보여 준다 */
    static final Duration UNDATED = Duration.ofDays(14);

    /** 눈에 보이지 않는 글자 (폭 없는 빈칸 등. 그림 문자 앞에 섞여 있다) */
    private static final Pattern INVISIBLE = Pattern.compile("\\p{Cf}");
    /** "쿠폰코드 : ABC", "쿠폰 번호: ABC, DEF", "쿠폰코드1(대소문자 구분) 👉 ABC", "쿠폰 : ABC". 뒤가 비었으면 다음 줄부터 코드가 있다 */
    private static final Pattern CODE = Pattern.compile("쿠폰(?:\\s*(?:코드|번호)(?:\\s*\\d{1,2}(?=\\s*[:：.)]))?(?:\\s*\\([^()]*\\))?|(?=\\s*[:：]))([^\\p{L}\\p{N}]*)(.*)$");
    private static final Pattern TOKEN = Pattern.compile("\\G[\\s,/·&+「」『』\\[\\]\"'“”‘’<>]*(?:및\\s*)?([A-Za-z0-9][A-Za-z0-9_-]{3,31})(?![\\p{L}\\p{N}_-]|://|\\.[A-Za-z0-9])");
    /** 코드만 적힌 줄 */
    private static final Pattern CODE_LINE = Pattern.compile("[^\\p{L}\\p{N}]*([A-Za-z0-9][A-Za-z0-9_-]{3,31})[^\\p{L}\\p{N}_-]*");
    /** "쿠폰 보상", "보상 내용 : …" */
    private static final Pattern REWARDS = Pattern.compile("^[^\\p{L}\\p{N}]*(?:쿠폰\\s*)?(?:보상|구성품?)(?:\\s*(?:내용|목록|안내|구성))?\\s*(?:[:：]\\s*(.*))?$");
    private static final Pattern BULLET = Pattern.compile("^[\\-–—•·ㆍ▪■□◆◇●○▶*]\\s*(.+)$");
    private static final String TIME = "(?:\\s*\\(?[월화수목금토일](?:요일)?\\)?)?(?:\\s*,?\\s*(오전|오후|새벽|아침|낮|저녁|밤)?\\s*(\\d{1,2})\\s*(?::\\s*(\\d{2})|시(?:\\s*(\\d{1,2})\\s*분)?))?";
    /** "1월 14일(목) 10시59분", "12월 31일 23:59", "2027.01.14 오전 10:59", "27.01.14" */
    private static final Pattern DATE = Pattern.compile("(?<![\\d.])(?:(\\d{4}|\\d{2})\\s*[년./-]\\s*)?(\\d{1,2})\\s*[월./]\\s*(\\d{1,2})(?!\\d)\\s*일?" + TIME);
    /** "1월 2일 ~ 14일 10:59"의 뒤쪽 */
    private static final Pattern DAY = Pattern.compile("^\\s*()()(\\d{1,2})\\s*일" + TIME);
    private static final Pattern RANGE = Pattern.compile("[~∼～〜]|부터");
    private static final Pattern PERIOD = Pattern.compile("기간|기한|까지|마감|만료|종료|[~∼～〜]");
    /** 쿠폰의 기한이 적힌 줄 */
    private static final Pattern COUPON_PERIOD = Pattern.compile("쿠폰|사용|유효|등록|입력|교환");
    /** 쿠폰이 아닌 다른 것의 기간 */
    private static final Pattern OTHER_PERIOD = Pattern.compile("점검|이벤트|업데이트|픽업|모집|방송|당첨|발표");

    /**
     * 쿠폰 하나
     *
     * @param postId   코드가 적힌 글의 번호
     * @param expires  만료 시각. 글에 날짜만 있으면 그날 끝을 UTC 0시로 준다 (리딤코드 목록의 규칙: 화면이 "1월 14일까지"로 보여 준다). 모르면 null
     */
    record Coupon(String code, List<String> rewards, Instant expires, String postId, String url, Instant postedAt) {

        Coupon {
            rewards = rewards == null ? List.of() : List.copyOf(rewards);
        }

        /** 이때까지 보여 준다 */
        Instant until() {
            return expires != null ? expires : postedAt == null ? Instant.EPOCH : postedAt.plus(UNDATED);
        }
    }

    private record Deadline(Instant at, LocalDate day, boolean timed) {
    }

    private TrickcalCoupons() {
    }

    /** 글 모두에서 (새 글부터). 같은 코드가 두 글에 있으면 새 글의 것을 쓰고, 거기 없는 것은 옛 글로 채운다 */
    static List<Coupon> parse(List<YoutubePosts.Post> posts, Instant now) {
        Map<String, Coupon> out = new LinkedHashMap<>();
        for (YoutubePosts.Post post : posts) {
            for (Coupon coupon : read(post, now)) {
                out.merge(coupon.code(), coupon, (newer, older) -> new Coupon(newer.code(), newer.rewards().isEmpty() ? older.rewards() : newer.rewards(),
                        newer.expires() != null ? newer.expires() : older.expires(), newer.postId(), newer.url(),
                        older.postedAt() != null ? older.postedAt() : newer.postedAt()));
            }
        }
        return List.copyOf(out.values());
    }

    /** 코드(들) 한 벌과 그 보상. line은 코드가 적힌 줄 */
    private record Block(Set<String> codes, Set<String> rewards, int line) {
    }

    /** 글 하나의 쿠폰. 쿠폰 글이 아니면 빈 목록 */
    static List<Coupon> read(YoutubePosts.Post post, Instant now) {
        List<String> lines = INVISIBLE.matcher(post.text()).replaceAll("").lines().map(line -> line.replace('\u00a0', ' ').strip())
                .filter(line -> !line.isEmpty()).toList();
        List<Block> blocks = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        Set<String> rewards = new LinkedHashSet<>();
        // 보상이 코드보다 먼저 적힌 글인지: 그러면 코드마다 바로 위의 보상이 그 코드의 것이다
        boolean rewardsFirst = false;
        boolean listing = false;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            Set<String> codes = codes(lines, i);
            // 입력 방법에서 같은 코드를 다시 적은 줄은 새 쿠폰이 아니다
            codes.removeAll(seen);
            if (!codes.isEmpty()) {
                seen.addAll(codes);
                if (blocks.isEmpty()) {
                    rewardsFirst = !rewards.isEmpty();
                }
                if (!rewardsFirst) {
                    rewards = new LinkedHashSet<>();
                }
                blocks.add(new Block(codes, rewards, i));
                if (rewardsFirst) {
                    rewards = new LinkedHashSet<>();
                }
                listing = false;
                continue;
            }
            Matcher heading = REWARDS.matcher(line);
            if (heading.matches()) {
                listing = true;
                if (heading.group(1) != null) {
                    reward(heading.group(1), rewards);
                }
                continue;
            }
            Matcher bullet = BULLET.matcher(line);
            if (listing && bullet.matches()) {
                reward(bullet.group(1), rewards);
            } else {
                listing = false;
            }
        }
        if (blocks.isEmpty()) {
            return List.of();
        }
        Instant near = post.postedAt() == null ? now : post.postedAt();
        Instant common = deadline(lines, near);
        List<Coupon> out = new ArrayList<>();
        for (int i = 0; i < blocks.size(); i++) {
            Block block = blocks.get(i);
            Instant expires = common;
            if (blocks.size() > 1) {
                // 코드가 여러 벌이면 그 코드부터 다음 코드 앞까지에 적힌 기한을 먼저 본다
                Instant own = deadline(lines.subList(block.line(), i + 1 < blocks.size() ? blocks.get(i + 1).line() : lines.size()), near);
                expires = own != null ? own : common;
            }
            for (String code : block.codes()) {
                out.add(new Coupon(code, List.copyOf(block.rewards()), expires, post.id(), post.url(), post.postedAt()));
            }
        }
        return out;
    }

    /** i번째 줄이 알리는 코드 (제목만 있으면 그 아래 줄들). 없으면 빈 것 */
    private static Set<String> codes(List<String> lines, int i) {
        Set<String> out = new LinkedHashSet<>();
        Matcher heading = CODE.matcher(lines.get(i));
        if (!heading.find()) {
            return out;
        }
        String rest = heading.group(2);
        if (rest.isBlank()) {
            for (int next = i + 1; next < lines.size(); next++) {
                Matcher line = CODE_LINE.matcher(lines.get(next));
                if (!line.matches()) {
                    break;
                }
                out.add(line.group(1));
            }
            return out;
        }
        Matcher token = TOKEN.matcher(rest);
        int end = 0;
        while (token.find()) {
            // 둘째부터는 글자가 든 것만 ("ABCD 2027.01.14까지"의 2027은 코드가 아니다)
            if (out.isEmpty() || token.group(1).matches(".*[A-Za-z].*")) {
                out.add(token.group(1));
            }
            end = token.end();
        }
        // "쿠폰 코드 COUPON 입력 안내"처럼 나누는 표시 없이 말이 이어지면 코드가 아니다
        if (heading.group(1).isBlank() && rest.substring(end).matches(".*\\p{L}.*")) {
            out.clear();
        }
        return out;
    }

    private static void reward(String text, Set<String> rewards) {
        String item = text.strip();
        if (!item.isEmpty() && item.length() <= MAX_REWARD_LENGTH && rewards.size() < MAX_REWARDS) {
            rewards.add(item);
        }
    }

    /**
     * 기한: 첫 줄(제목)의 것, 쿠폰의 기간이라고 적힌 줄, 그 밖의 기간 줄 차례로 찾는다. 점검·이벤트 기간은 보지 않는다.
     * 날짜만 있으면 다른 줄에 적힌 같은 날짜의 시각으로 채운다
     */
    private static Instant deadline(List<String> lines, Instant near) {
        List<Deadline> title = new ArrayList<>();
        List<Deadline> coupon = new ArrayList<>();
        List<Deadline> other = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            Deadline here = PERIOD.matcher(line).find() ? end(line, near) : null;
            if (here == null) {
                continue;
            }
            if (i == 0) {
                title.add(here);
            } else if (COUPON_PERIOD.matcher(line).find()) {
                coupon.add(here);
            } else if (!OTHER_PERIOD.matcher(line).find()) {
                other.add(here);
            }
        }
        List<Deadline> all = new ArrayList<>(title);
        all.addAll(coupon);
        all.addAll(other);
        if (all.isEmpty()) {
            return null;
        }
        Deadline first = all.getFirst();
        return all.stream().filter(here -> here.timed() && here.day().equals(first.day())).findFirst().orElse(first).at();
    }

    /** 기간의 끝 ("12월 24일 ~ 31일 23:59"는 31일). 끝이 적혀 있지 않으면("1월 2일 ~ 별도 안내 시까지") null */
    private static Deadline end(String line, Instant near) {
        int from = 0;
        Matcher range = RANGE.matcher(line);
        while (range.find()) {
            from = range.end();
        }
        String tail = line.substring(from);
        Matcher date = DATE.matcher(tail);
        Deadline out = null;
        while (date.find()) {
            Deadline here = deadline(date, date.group(1), date.group(2), near);
            out = here == null ? out : here;
        }
        if (out != null || from == 0) {
            return out;
        }
        // 뒤쪽에 달이 없으면 앞쪽의 달
        Matcher day = DAY.matcher(tail);
        Matcher start = DATE.matcher(line.substring(0, from));
        return day.find() && start.find() ? deadline(day, start.group(1), start.group(2), near) : null;
    }

    private static Deadline deadline(Matcher date, String year, String monthOfYear, Instant near) {
        try {
            int month = Integer.parseInt(monthOfYear);
            int dayOfMonth = Integer.parseInt(date.group(3));
            LocalDate day = year != null ? LocalDate.of(Integer.parseInt(year.length() == 2 ? "20" + year : year), month, dayOfMonth) : closest(month, dayOfMonth, near);
            if (date.group(5) == null) {
                return new Deadline(day.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant(), day, false);
            }
            int hour = Integer.parseInt(date.group(5));
            String minutes = date.group(6) != null ? date.group(6) : date.group(7);
            int minute = minutes == null ? 0 : Integer.parseInt(minutes);
            if (date.group(4) != null && hour >= 1 && hour <= 12) {
                hour = switch (date.group(4)) {
                    case "오후", "저녁" -> hour % 12 + 12;
                    case "낮" -> hour < 6 ? hour + 12 : hour;
                    // 밤 11시는 23시, 밤 12시는 그날이 끝날 때
                    case "밤" -> hour >= 6 ? hour + 12 : hour;
                    default -> hour % 12;
                };
            }
            if (hour > 24 || minute > 59) {
                return null;
            }
            // "10시59분까지"는 그 분이 끝날 때까지
            Instant at = day.atStartOfDay(KST).plusHours(hour).plusMinutes(minute % 10 == 9 ? minute + 1 : minute).toInstant();
            // UTC 0시(한국 시간 9시)는 "날짜만 안다"는 뜻으로 쓰는 값이라 1초 비킨다
            return new Deadline(at.getEpochSecond() % 86_400 == 0 ? at.minusSeconds(1) : at, day, true);
        } catch (DateTimeException | NumberFormatException e) {
            return null;
        }
    }

    /** 해가 적히지 않은 날짜: 올라온 때와 가장 가까운 해 (12월에 올라온 "1월 14일"은 다음 해) */
    private static LocalDate closest(int month, int day, Instant near) {
        LocalDate base = LocalDate.ofInstant(near, KST);
        LocalDate best = null;
        for (int year = base.getYear() - 1; year <= base.getYear() + 1; year++) {
            if (month == 2 && day == 29 && !java.time.Year.isLeap(year)) {
                continue;
            }
            LocalDate candidate = LocalDate.of(year, month, day);
            if (best == null || Math.abs(candidate.toEpochDay() - base.toEpochDay()) < Math.abs(best.toEpochDay() - base.toEpochDay())) {
                best = candidate;
            }
        }
        if (best == null) {
            throw new DateTimeException("no such day near " + base);
        }
        return best;
    }
}
