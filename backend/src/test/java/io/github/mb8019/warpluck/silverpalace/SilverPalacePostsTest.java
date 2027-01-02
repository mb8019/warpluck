package io.github.mb8019.warpluck.silverpalace;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

import io.github.mb8019.warpluck.broadcast.YoutubePosts;
import io.github.mb8019.warpluck.silverpalace.SilverPalaceRewardList.Reward;

/** 2027-01-01에 받은 진짜 게시물 글(posts.html: 필요한 칸만 남김)로 본다 */
class SilverPalacePostsTest {

    static final String CHANNEL = "UC53zdVfeiX0CSqm-pwol-3A";
    private static final Instant NOW = Instant.parse("2027-01-01T12:00:00Z");

    private static String page() throws IOException {
        return Files.readString(Path.of("src/test/resources/silverpalace/posts.html"), StandardCharsets.UTF_8);
    }

    private static Reward read(String text) {
        return SilverPalacePosts.read("UgkxTEST0000", text, NOW);
    }

    @Test
    void realPostsGiveOnlyTheRewardPosts() throws IOException {
        SilverPalacePosts.Page page = SilverPalacePosts.parse(page(), CHANNEL, NOW);
        // 게시물 10개 가운데 보상 글만 (이야기·복장 소개·스티커·크라임 씬 안내 글은 빠진다)
        assertThat(page.rewards()).extracting(Reward::id).containsExactly("Ugkx_bFhMiwXvvv3IM1Y4e-Z3TkeKSsC_9Vu", "UgkxK6U9gnEOlmJneLlpPyq_vKyqWRtMVMhG",
                "Ugkxe9vRfmQfKlGad2RcrHRPE0ymb03giKcm", "Ugkx_2orTCqm281jL4gDqW-Y9BhlmVAbF7yo", "UgkxeTpgch4EnEf1f3bby8sTTDmwmUJvwUN3");
        assertThat(page.shown()).hasSize(10).allSatisfy(id -> assertThat(id.length()).isLessThanOrEqualTo(40));

        // "Distribution Period: 2026/12/31 15:00 (UTC+8) – … 2027/01/25 05:59 (UTC+8)"
        assertThat(page.rewards().get(0)).isEqualTo(new Reward("Ugkx_bFhMiwXvvv3IM1Y4e-Z3TkeKSsC_9Vu", "mail",
                "Recent Issue Fixes and Additional Compensation", List.of("리액터 결정 ×300", "안정제 ×15"), List.of(), Instant.parse("2026-12-31T12:00:00Z"),
                Instant.parse("2026-12-31T07:00:00Z"), Instant.parse("2027-01-24T21:59:00Z"),
                "https://www.youtube.com/post/Ugkx_bFhMiwXvvv3IM1Y4e-Z3TkeKSsC_9Vu"));
        // 개수가 없는 이벤트 보상, 서버 시간(UTC+8)의 기간 2026/12/31 04:00 – 2027/01/14 03:59:59
        Reward event = page.rewards().get(1);
        assertThat(event.kind()).isEqualTo("event");
        assertThat(event.items()).containsExactly("리액터 결정", "<만물 연구> 확장편", "재연의 도금 책갈피", "온스");
        assertThat(event.from()).isEqualTo("2026-12-30T20:00:00Z");
        assertThat(event.until()).isEqualTo("2027-01-13T19:59:59Z");
        // 인사로 시작하는 글의 제목은 그다음 문장, 기한이 없으면 null
        Reward gift = page.rewards().get(4);
        assertThat(gift.title()).isEqualTo("The Silver Palace launch celebration is underway!");
        assertThat(gift.items()).containsExactly("판별 탄환 ×10");
        assertThat(gift.until()).isNull();
    }

    @Test
    void readsCodesAndGiveaways() {
        Reward code = read("Special Program Redeem Code\nCode: SILVERGIFT2027\nReactor Crystal x 1,600\nValid until 2027/02/01");
        assertThat(code.kind()).isEqualTo("code");
        assertThat(code.codes()).containsExactly("SILVERGIFT2027");
        assertThat(code.items()).containsExactly("리액터 결정 ×1,600");
        assertThat(code.from()).isNull();
        // 시각이 없는 마지막 날은 그날이 끝날 때(UTC+8)
        assertThat(code.until()).isEqualTo("2027-02-01T16:00:00Z");
        // 한 문장에 여러 개, 쉼표와 마침표로 끝나는 개수
        assertThat(read("Log in to claim Judgement Shot ×10, Ounces ×30,000 and Stabiliser ×5.").items())
                .containsExactly("판별 탄환 ×10", "온스 ×30,000", "안정제 ×5");
        assertThat(read("Claim Reactor Crystals ×60 now").items()).containsExactly("리액터 결정 ×60");
        // 모르는 아이템은 영어 그대로
        Reward giveaway = read("Fan Art Giveaway\nTen winners will be drawn. Rewards: Moon Ticket ×2");
        assertThat(giveaway.kind()).isEqualTo("giveaway");
        assertThat(giveaway.items()).containsExactly("Moon Ticket ×2");
    }

    @Test
    void postsWithoutRewardsAreLeftOut() {
        assertThat(read("")).isNull();
        assertThat(read("A Guide to the Perfect Crime Scene\nShe presents three rules.")).isNull();
        // 개수 모양이지만 준다는 말이 없는 글, 배율, 코드라는 말뿐인 글
        assertThat(read("New Weapon\nDamage ×2 for 10 seconds")).isNull();
        assertThat(read("Event Rewards")).isNull();
        assertThat(read("Claim the night. Speed ×1.5")).isNull();
        assertThat(read("Use the code of honor. Dress code: ELEGANT")).isNull();
    }

    @Test
    void wordingVariants() {
        // 한 줄에 적은 이벤트 보상, 다음 줄의 코드, 코드 여럿, 이름 속 쌍점
        assertThat(read("Event Rewards: Reactor Crystal ×300, Ounces ×30,000").items()).containsExactly("리액터 결정 ×300", "온스 ×30,000");
        assertThat(read("Redeem Code:\nSILVER2027").codes()).containsExactly("SILVER2027");
        assertThat(read("Redeem Codes: SILVER2027, PALACE2027 and JPOOH").codes()).containsExactly("SILVER2027", "PALACE2027", "JPOOH");
        assertThat(read("Gift\nThe Science of All Things: Volume III ×3").items()).containsExactly("<만물 연구> 확장편 ×3");
        assertThat(read("Event rewards will be sent via in-game mail after the event.")).isNull();
        assertThat(read("Event Rewards\nRewards will be sent by mail")).isNull();
        assertThat(read("REDEEM CODE RELEASE\nStay tuned")).isNull();
        assertThat(read("Silver Palace × 7-Eleven\nVisit for rewards")).isNull();
    }

    @Test
    void theClaimPeriodWinsOverOtherPeriods() {
        Reward update = read("Maintenance Compensation\nMaintenance Period: 2027/01/25 06:00 – 2027/01/25 12:00 (UTC+8)\nReactor Crystal ×300\n"
                + "Distribution Period: 2027/01/25 12:00 (UTC+8) – 2027/03/08 05:59 (UTC+8)");
        assertThat(update.from()).isEqualTo("2027-01-25T04:00:00Z");
        assertThat(update.until()).isEqualTo("2027-03-07T21:59:00Z");
        // 점검 시간만 있으면 기한으로 읽지 않는다
        assertThat(read("Gift\nOunces ×1\nMaintenance Period: 2027/01/25 06:00 – 2027/01/25 12:00").until()).isNull();
        // 같은 날 끝나는 기간, 끝에 한 번만 적힌 시간대
        Reward day = read("Gift\nOunces ×1\nDistribution Period: 2027/01/05 10:00 – 18:00 (UTC+9)");
        assertThat(day.from()).isEqualTo("2027-01-05T01:00:00Z");
        assertThat(day.until()).isEqualTo("2027-01-05T09:00:00Z");
    }

    @Test
    void oddDatesAreIgnored() {
        assertThat(read("Gift\nOunces ×10\nDistribution Period: 2027/13/45 99:99 – 2027/02/30").until()).isNull();
        // 끝이 시작보다 이르면 읽지 않은 것으로
        assertThat(read("Gift\nOunces ×10\nEvent Duration: 2027/02/01 – 2026/01/01").until()).isNull();
        // 시작만 적힌 기간
        Reward open = read("Gift\nOunces ×10\nDistribution Period: from 2027/01/05 10:00 (UTC+9)");
        assertThat(open.from()).isEqualTo("2027-01-05T01:00:00Z");
        assertThat(open.until()).isNull();
    }

    @Test
    void relativeTimes() {
        assertThat(YoutubePosts.ago("9 hours ago", NOW)).isEqualTo("2027-01-01T03:00:00Z");
        assertThat(YoutubePosts.ago("1 day ago (edited)", NOW)).isEqualTo("2026-12-31T12:00:00Z");
        assertThat(YoutubePosts.ago("1 month ago", NOW)).isEqualTo("2026-12-02T12:00:00Z");
        assertThat(YoutubePosts.ago("방금 전", NOW)).isNull();
    }

    /** 아주 긴 글에서도 오래 걸리지 않는다 (정규식이 되돌아가며 헤매지 않게) */
    @Test
    void longOddTextIsFast() {
        String text = "Gift " + "Aa ".repeat(20_000) + "\n" + "A of the ".repeat(20_000) + "\n" + "Period until ".repeat(5_000) + "\n" + "Code: ".repeat(20_000);
        org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(java.time.Duration.ofSeconds(3), () -> read(text));
    }

    @Test
    void oddPagesAreNotAnEmptyList() throws IOException {
        assertThat(SilverPalacePosts.parse(null, CHANNEL, NOW)).isNull();
        assertThat(SilverPalacePosts.parse("<html>Before you continue</html>", CHANNEL, NOW)).isNull();
        assertThat(SilverPalacePosts.parse("var ytInitialData = {oops;</script>", CHANNEL, NOW)).isNull();
        assertThat(SilverPalacePosts.parse("var ytInitialData = {\"a\":[]};</script>", CHANNEL, NOW)).isNull();
        assertThat(SilverPalacePosts.parse("var ytInitialData = {\"backstagePostRenderer\":{\"postId\":7,\"contentText\":null}};</script>", CHANNEL, NOW).rewards()).isEmpty();
        // 다른 채널의 글을 공유한 것은 뺀다
        assertThat(SilverPalacePosts.parse(page(), "UCAAAAAAAAAAAAAAAAAAAAAA", NOW).rewards()).isEmpty();
    }
}
