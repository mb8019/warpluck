package io.github.mb8019.warpluck.trickcal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

import io.github.mb8019.warpluck.broadcast.YoutubePosts;
import io.github.mb8019.warpluck.trickcal.TrickcalCoupons.Coupon;

class TrickcalCouponsTest {

    static final String CHANNEL = "UCI37oS0O5OlmQNeiyIywEAQ";
    private static final Instant NOW = Instant.parse("2027-01-02T06:00:00Z");

    static String page() throws IOException {
        return Files.readString(Path.of("src/test/resources/trickcal/posts.html"), StandardCharsets.UTF_8);
    }

    private static List<Coupon> read(String text) {
        return TrickcalCoupons.read(new YoutubePosts.Post("UgkxTEST0000", text, NOW), NOW);
    }

    private static Instant expires(String title) {
        List<Coupon> coupons = read(title + "\n쿠폰코드 : ABCD1234");
        assertThat(coupons).hasSize(1);
        return coupons.getFirst().expires();
    }

    @Test
    void readsTheRealPosts() throws IOException {
        List<YoutubePosts.Post> posts = YoutubePosts.read(page(), CHANNEL, NOW);
        assertThat(posts).hasSize(10);
        List<Coupon> coupons = TrickcalCoupons.parse(posts, NOW);
        assertThat(coupons).extracting(Coupon::code, Coupon::expires, Coupon::postId, Coupon::postedAt).containsExactly(
                tuple("NEWYEARGIFT", Instant.parse("2027-01-14T02:00:00Z"), "Ugkx6Sg1L_4qYoJLwbVEM0vwySyQKPLtJ07J", Instant.parse("2026-12-29T06:00:00Z")),
                tuple("SANTACUAYO", Instant.parse("2026-12-31T15:00:00Z"), "Ugkx-r1KBQM7FuUdgXjJpDBGawsOgaHjj4k0", Instant.parse("2026-12-25T06:00:00Z")));
        assertThat(coupons.get(0).rewards()).containsExactly("엘리프 2,027개");
        assertThat(coupons.get(1).rewards()).hasSize(9).startsWith("크리스마스의 온기 이름 꾸미기", "딥다크 초콜릿 아이스크림 1개").endsWith("부쉬 드 노엘 1개");
        assertThat(coupons.get(0).url()).isEqualTo("https://www.youtube.com/post/Ugkx6Sg1L_4qYoJLwbVEM0vwySyQKPLtJ07J");
    }

    @Test
    void readsTheDeadlineInItsManyShapes() {
        assertThat(expires("[쿠폰] 안내(~1월 14일 10시59분)")).isEqualTo("2027-01-14T02:00:00Z");
        assertThat(expires("[쿠폰] 안내(~1월 14일(목) 오후 11:59)")).isEqualTo("2027-01-14T15:00:00Z");
        assertThat(expires("[쿠폰] 안내(~1월 14일 오전 12시 30분까지)")).isEqualTo("2027-01-13T15:30:00Z");
        assertThat(expires("[쿠폰] 안내(~1월 14일 11시)")).isEqualTo("2027-01-14T02:00:00Z");
        assertThat(expires("[쿠폰] 안내(~1월 14일 24:00)")).isEqualTo("2027-01-14T15:00:00Z");
        assertThat(expires("[쿠폰] 안내(1월 2일 18:00 ~ 1월 31일 23:59)")).isEqualTo("2027-01-31T15:00:00Z");
        assertThat(expires("쿠폰 안내\n사용 기간 : 2026.12.30 11:00 ~ 2027.01.14 10:59")).isEqualTo("2027-01-14T02:00:00Z");
        // 한국 시간 오전 9시에 끝나면 UTC 0시라 "날짜만 안다"로 읽히지 않게 비킨다
        assertThat(expires("[쿠폰] 안내(~1월 14일 8시59분)")).isEqualTo("2027-01-13T23:59:59Z");
        // 날짜만: 그날 끝을 UTC 0시로. 본문에 같은 날의 시각이 있으면 그것을
        assertThat(expires("[쿠폰] 안내(~1월 26일)")).isEqualTo("2027-01-27T00:00:00Z");
        assertThat(expires("[쿠폰] 안내(~1월 26일)\n사용 기간: 1월 11일 18:00 ~ 1월 26일 10:59")).isEqualTo("2027-01-26T02:00:00Z");
        assertThat(expires("[쿠폰] 안내(~1월 26일)\n점검 기간: 1월 7일 11:00 ~ 1월 7일 17:00")).isEqualTo("2027-01-27T00:00:00Z");
        // 끝에 달이 없거나, 끝이 적혀 있지 않은 기간
        assertThat(expires("쿠폰\n사용 기간 : 1월 2일 11:00 ~ 14일 10:59")).isEqualTo("2027-01-14T02:00:00Z");
        assertThat(expires("쿠폰\n사용 기간 : 1월 2일 11:00부터 1월 14일 10:59까지")).isEqualTo("2027-01-14T02:00:00Z");
        assertThat(expires("쿠폰\n사용 기간 : 1월 2일 11:00 ~ 별도 안내 시까지")).isNull();
        // 이벤트 기간은 쿠폰의 기한이 아니다
        assertThat(expires("쿠폰\n이벤트 기간: 12월 20일 ~ 1월 1일 10:59\n쿠폰 사용 기한 : 1월 31일")).isEqualTo("2027-02-01T00:00:00Z");
        assertThat(expires("쿠폰 안내(~1월 14일 목요일 낮 12시)")).isEqualTo("2027-01-14T03:00:00Z");
        assertThat(expires("쿠폰 안내(~1월 14일 밤 11시 59분)")).isEqualTo("2027-01-14T15:00:00Z");
        assertThat(expires("쿠폰 안내(~27.01.14 10:59)")).isEqualTo("2027-01-14T02:00:00Z");
        // 없거나 틀린 날짜
        assertThat(expires("[쿠폰] 깜짝 쿠폰 안내")).isNull();
        assertThat(expires("[쿠폰] 안내(~13월 40일 10:59)")).isNull();
        assertThat(expires("[쿠폰] 안내(~2월 29일 10:59)")).isNotNull();
        assertThat(expires("[쿠폰] 안내(~1월 14일 99:99)")).isNull();
    }

    @Test
    void picksTheYearClosestToThePost() {
        YoutubePosts.Post late = new YoutubePosts.Post("UgkxTEST0000", "[쿠폰] 안내(~11월 26일 10:59)\n쿠폰코드 : ABCD1234", Instant.parse("2026-12-03T00:00:00Z"));
        assertThat(TrickcalCoupons.read(late, NOW).getFirst().expires()).isEqualTo("2026-11-26T02:00:00Z");
    }

    @Test
    void readsCodesAndTheirOwnRewards() {
        assertThat(read("쿠폰 안내\n쿠폰 번호: Abc_12-3 및 DEFG, hijk\n쿠폰 보상 : 엘리프 500개")).extracting(Coupon::code, Coupon::rewards)
                .containsExactly(tuple("Abc_12-3", List.of("엘리프 500개")), tuple("DEFG", List.of("엘리프 500개")), tuple("hijk", List.of("엘리프 500개")));
        assertThat(read("쿠폰코드\n「NEXTLINE1」\n보상 내용\n• 골드 1개\n본문\n- 상관없는 줄")).extracting(Coupon::code, Coupon::rewards)
                .containsExactly(tuple("NEXTLINE1", List.of("골드 1개")));
        assertThat(read("쿠폰코드 : FIRST1\n쿠폰 보상\n- 하나\n쿠폰코드 : SECOND2\n쿠폰 보상\n- 둘")).extracting(Coupon::code, Coupon::rewards)
                .containsExactly(tuple("FIRST1", List.of("하나")), tuple("SECOND2", List.of("둘")));
        assertThat(read("쿠폰 보상\n- 먼저\n쿠폰코드 : AFTER1")).extracting(Coupon::rewards).containsExactly(List.of("먼저"));
    }

    @Test
    void readsTheOtherShapesOfACode() {
        for (String text : List.of("쿠폰코드(대소문자 구분) : GIFT1", "쿠폰코드 👉 GIFT1", "쿠폰코드 - GIFT1", "쿠폰코드1 : GIFT1", "[쿠폰코드]\nGIFT1", "쿠폰코드\n- GIFT1",
                "쿠폰 : GIFT1", "쿠폰코드 GIFT1", "쿠폰코드 : GIFT1 2027.01.14까지", "쿠폰코드 : GIFT1 (대소문자 구분)")) {
            assertThat(read(text)).as(text).extracting(Coupon::code).containsExactly("GIFT1");
        }
        assertThat(read("쿠폰 코드\n▶ ONE1\n▶ TWO2\n쿠폰 보상\n- 골드")).extracting(Coupon::code, Coupon::rewards)
                .containsExactly(tuple("ONE1", List.of("골드")), tuple("TWO2", List.of("골드")));
    }

    @Test
    void keepsEachCodesOwnRewardsAndDeadline() {
        // 입력 방법에서 코드를 다시 적어도 보상이 남는다
        assertThat(read("쿠폰코드 : GIFT1\n쿠폰 보상\n- 골드\n입력 방법\n- 쿠폰 코드 GIFT1 입력")).extracting(Coupon::rewards).containsExactly(List.of("골드"));
        assertThat(read("쿠폰 보상\n- 하나\n쿠폰코드 : AAAA\n쿠폰 보상\n- 둘\n쿠폰코드 : BBBB")).extracting(Coupon::code, Coupon::rewards)
                .containsExactly(tuple("AAAA", List.of("하나")), tuple("BBBB", List.of("둘")));
        assertThat(read("쿠폰 안내\n쿠폰코드 : AAAA\n사용 기한 : ~1월 5일 10:59\n쿠폰코드 : BBBB\n사용 기한 : ~1월 31일 10:59")).extracting(Coupon::code, Coupon::expires)
                .containsExactly(tuple("AAAA", Instant.parse("2027-01-05T02:00:00Z")), tuple("BBBB", Instant.parse("2027-01-31T02:00:00Z")));
    }

    @Test
    void ignoresPostsWithoutACode() {
        assertThat(read("쿠폰 코드를 입력하고 보상을 받아가세요!")).isEmpty();
        assertThat(read("쿠폰 코드 : 추후 공개됩니다")).isEmpty();
        assertThat(read("쿠폰 코드\nhttp://coupon.a.prod.service.trickcal.io")).isEmpty();
        assertThat(read("쿠폰 코드 입력 방법\nhttps://www.trickcal.com")).isEmpty();
        assertThat(read("쿠폰코드 COUPON 입력 안내")).isEmpty();
        assertThat(read("쿠폰은 COUPON")).isEmpty();
        assertThat(read("")).isEmpty();
        assertThat(read("쿠폰코드 : " + "A".repeat(50))).isEmpty();
    }

    @Test
    void theNewerPostWinsAndTheOlderOneFillsTheGaps() {
        Instant first = Instant.parse("2026-12-20T00:00:00Z");
        List<Coupon> merged = TrickcalCoupons.parse(List.of(
                new YoutubePosts.Post("UgkxNEW00000", "[쿠폰] 기한 연장(~1월 20일 10:59)\n쿠폰코드 : SAMECODE", NOW),
                new YoutubePosts.Post("UgkxOLD00000", "[쿠폰] 안내(~1월 10일 10:59)\n쿠폰코드 : SAMECODE\n쿠폰 보상\n- 엘리프 1개", first)), NOW);
        assertThat(merged).containsExactly(new Coupon("SAMECODE", List.of("엘리프 1개"), Instant.parse("2027-01-20T02:00:00Z"), "UgkxNEW00000",
                "https://www.youtube.com/post/UgkxNEW00000", first));
    }
}
