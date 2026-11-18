package io.github.mb8019.warpluck.limbus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class LimbusRewardsTest {

    /** 실제 스팀 공지(한국어판) 7편을 줄여 둔 자료 (2026-11-13에 받은 것) */
    static String fixture() {
        try {
            return Files.readString(Path.of("src/test/resources/limbus/events-ko.json"), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Test
    void readsMailRewardsFromRealNotices() {
        JsonNode events = JsonMapper.shared().readTree(fixture());
        // 업데이트 안내, 사용한 광기 환불, 특정 구매자의 유료 광기 차액은 우편 기한이 없어서 빠진다
        assertThat(LimbusRewards.parse(events, 1973530))
                .extracting(LimbusRewards.Reward::id, LimbusRewards.Reward::name, LimbusRewards.Reward::items, LimbusRewards.Reward::from,
                        LimbusRewards.Reward::until)
                .containsExactly(
                        tuple("690899935132909892#0", "제10회 발푸르기스의 밤 인격 상향 조정 및 전투 기획에 대한 사과 보상", "광기 ×1,300",
                                Instant.parse("2026-11-12T14:00:00Z"), Instant.parse("2026-11-26T01:00:00Z")),
                        tuple("669495150925316593#0", "6/25 정기 업데이트 오류 보상", "광기 ×500",
                                Instant.parse("2026-06-25T12:00:00Z"), Instant.parse("2026-07-02T01:00:00Z")),
                        // 한 공지에 보상이 둘이면 둘 다 (각자 기한을 읽고, 다음 보상의 줄을 빌려 오지 않는다)
                        tuple("500600020792246631#0", "로보토미 E.G.O::호넷【변조】 뫼르소의 서포트 패시브 오류 수정 보상", "광기 ×300",
                                Instant.parse("2026-03-05T12:00:00Z"), Instant.parse("2026-03-12T01:00:00Z")),
                        tuple("500600020792246631#1", "1.100.0 버전에서 발생한 알려진 이슈 보상", "광기 ×500",
                                Instant.parse("2026-03-05T12:00:00Z"), Instant.parse("2026-03-12T01:00:00Z")),
                        // "보상 지급 대상", "일시 : 2026.03.16 (KST) 22:00 이후 수령 가능"처럼 모양이 조금 달라도
                        tuple("490467645760471993#0", "거울굴절철도 5호선 오류 보상 안내", "광기 ×500",
                                Instant.parse("2026-03-16T13:00:00Z"), Instant.parse("2026-03-26T01:00:00Z")));

        LimbusRewards.Reward latest = LimbusRewards.parse(events, 1973530).get(0);
        assertThat(latest.target()).isEqualTo("2026년 11월 26일 10:00 이전에 게임 계정을 생성한 모든 유저");
        assertThat(latest.notice()).isEqualTo("제10회 발푸르기스의 밤 이벤트의 인격 상향 조정 및 전투 기획에 대하여 사과드리고 안내드립니다.");
        assertThat(latest.url()).isEqualTo("https://store.steampowered.com/news/app/1973530/view/690899935132909892?l=koreana");
        assertThat(latest.postedAt()).isEqualTo(Instant.ofEpochSecond(1794487639));
    }

    @Test
    void itemsAndTimes() {
        assertThat(LimbusRewards.items("광기 x 1300")).isEqualTo("광기 ×1,300");
        assertThat(LimbusRewards.items("광기 x 1,300, 엔케팔린 모듈 x5")).isEqualTo("광기 ×1,300 · 엔케팔린 모듈 ×5");
        assertThat(LimbusRewards.items("광기 X 300")).isEqualTo("광기 ×300");
        // 모양을 모르면 적힌 그대로
        assertThat(LimbusRewards.items("광기 300개")).isEqualTo("광기 300개");

        assertThat(LimbusRewards.when("2026년 11/26 (목) 10:00 (KST)")).isEqualTo(Instant.parse("2026-11-26T01:00:00Z"));
        assertThat(LimbusRewards.when("2026년 11월 26일 (목) 10:00")).isEqualTo(Instant.parse("2026-11-26T01:00:00Z"));
        assertThat(LimbusRewards.when("2026.03.16 (KST) 22:00")).isEqualTo(Instant.parse("2026-03-16T13:00:00Z"));
        assertThat(LimbusRewards.when("2026 3월 12일 10:00")).isEqualTo(Instant.parse("2026-03-12T01:00:00Z"));
        // 시각이 없으면 그날 0시(한국 시간)
        assertThat(LimbusRewards.when("2026년 12/3 (목)")).isEqualTo(Instant.parse("2026-12-02T15:00:00Z"));
        assertThat(LimbusRewards.when("2026년 13/40 10:00")).isNull();
        assertThat(LimbusRewards.when("다음 정기 업데이트")).isNull();
        assertThat(LimbusRewards.when(null)).isNull();
    }

    @Test
    void onlyBlocksWithAMailDeadline() {
        String body = """
                [b][점검 연장 보상][/b]
                - 보상 내역 : 광기 x 300
                - 지급 대상 : 모든 관리자님
                2026년 12/10 (목) 10:00 (KST)까지 게임 내 우편을 통해 보상을 획득하실 수 있습니다.

                [기한 없는 보상]
                - 보상 내역 : 광기 x 100
                - 지급 일시 : 다음 정기 업데이트 이후

                [다른 안내]
                2026년 12/24 (목) 10:00 (KST)까지 게임 내 우편으로 받을 수 있어요.
                """;
        assertThat(LimbusRewards.rewards("123", "공지", null, body, 1973530))
                .extracting(LimbusRewards.Reward::id, LimbusRewards.Reward::name, LimbusRewards.Reward::items, LimbusRewards.Reward::target,
                        LimbusRewards.Reward::until)
                .containsExactly(tuple("123#0", "점검 연장 보상", "광기 ×300", "모든 관리자님", Instant.parse("2026-12-10T01:00:00Z")));
        // 이름 줄이 없어도 보상은 읽는다
        assertThat(LimbusRewards.rewards("9", "공지", null, "안내\n보상 내역 : 광기 x 50\n2026년 1/7 (목) 10:00 (KST)까지 게임 내 우편", 1)).singleElement()
                .satisfies(reward -> {
                    assertThat(reward.name()).isNull();
                    assertThat(reward.target()).isNull();
                    assertThat(reward.from()).isNull();
                });
    }

    @Test
    void readsALoginRewardWithAClaimPeriod() {
        // Project Moon 10주년 기념 보상 공지 (2026-11-17): 우편 문장 대신 "수령 기간 : 시작 이후 ~ 끝"
        String body = """
                [img]{STEAM_CLAN_IMAGE}/43587230/67519605a3c8132e716b14dbe62dcf38251a655c.png[/img]

                안녕하세요, 관리자님.

                [b][Project Moon 10주년 기념 보상]
                [/b]- 보상 내역 : 광기 x 1300, 3성 인격 출현 추출 티켓 x 1
                - 수령 기간 : 2026년 11월 19일 (목) 정기 업데이트 이후 ~ 2026년 12월 17일(목) 10:00(KST)
                - 계정당 1회 수령 가능

                ※ Project Moon 10주년 기념 보상은 수령 기간 내 게임 접속 시 즉시 수령 가능합니다.
                """;
        assertThat(LimbusRewards.rewards("690899935132911478", "Project Moon 10주년 기념 보상 지급 안내", null, body, 1973530)).singleElement()
                .satisfies(reward -> {
                    assertThat(reward.id()).isEqualTo("690899935132911478#0");
                    assertThat(reward.name()).isEqualTo("Project Moon 10주년 기념 보상");
                    assertThat(reward.items()).isEqualTo("광기 ×1,300 · 3성 인격 출현 추출 티켓 ×1");
                    // 시작 시각이 없으면 그날 0시(한국 시간), 끝은 적힌 시각
                    assertThat(reward.from()).isEqualTo(Instant.parse("2026-11-18T15:00:00Z"));
                    assertThat(reward.until()).isEqualTo(Instant.parse("2026-12-17T01:00:00Z"));
                    assertThat(reward.target()).isNull();
                });
        // 물결 없이 끝만 적어도, 날짜를 읽을 수 없으면 보상으로 보지 않는다
        assertThat(LimbusRewards.rewards("1", "공지", null, "보상 내역 : 광기 x 10\n- 수령 기한 : 2026년 12월 3일 (목) 10:00까지", 1))
                .singleElement().satisfies(reward -> assertThat(reward.until()).isEqualTo(Instant.parse("2026-12-03T01:00:00Z")));
        assertThat(LimbusRewards.rewards("2", "공지", null, "보상 내역 : 광기 x 10\n- 수령 기간 : 접속 후 7일", 1)).isEmpty();
    }

    @Test
    void oddResponsesReadNothing() {
        assertThat(LimbusRewards.parse(null, 1)).isEmpty();
        assertThat(LimbusRewards.parse(JsonMapper.shared().readTree("{\"success\":1}"), 1)).isEmpty();
        assertThat(LimbusRewards.parse(JsonMapper.shared().readTree(
                "{\"events\":[{\"gid\":\"../x\",\"announcement_body\":{\"body\":\"보상 내역 : 광기 x 1\\n2026년 1/7 10:00까지 게임 내 우편\"}},"
                        + "{\"gid\":\"5\",\"announcement_body\":{\"body\":null}}]}"), 1)).isEmpty();
        assertThat(LimbusRewards.rewards("1", "t", null, null, 1)).isEmpty();
    }
}
