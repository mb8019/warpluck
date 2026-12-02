package io.github.mb8019.warpluck.maplestory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class NexonStarforceTest {

    private static final LocalDate DAY = LocalDate.of(2026, 11, 30);

    /** 시도 하나의 JSON. extra는 덧붙이거나 바꿀 칸들 ("\"destroy_defence\":\"파괴 방지 적용\"") */
    static String attempt(int before, int after, String result, String... extra) {
        StringBuilder json = new StringBuilder("{\"id\":\"x\",\"character_name\":\"비밀캐릭터\",\"world_name\":\"스카니아\"");
        String all = String.join(",", extra);
        add(json, all, "item_upgrade_result", "\"" + result + "\"");
        add(json, all, "before_starforce_count", String.valueOf(before));
        add(json, all, "after_starforce_count", String.valueOf(after));
        add(json, all, "starcatch_result", "null");
        add(json, all, "superior_item_flag", "\"슈페리얼 장비 아님\"");
        add(json, all, "destroy_defence", "\"파괴 방지 미적용\"");
        add(json, all, "chance_time", "\"찬스타임 미적용\"");
        add(json, all, "event_field_flag", "\"파괴 방지 필드 이벤트 미적용\"");
        add(json, all, "upgrade_item", "null");
        add(json, all, "protect_shield", "\"프로텍트 실드 미적용\"");
        add(json, all, "target_item", "\"아케인셰이드 샤이닝로드\"");
        add(json, all, "date_create", "\"2026-11-30T21:03:11.000+09:00\"");
        add(json, all, "starforce_event_list", "[]");
        if (!all.isEmpty()) {
            json.append(',').append(all);
        }
        return json.append('}').toString();
    }

    private static void add(StringBuilder json, String extra, String name, String value) {
        if (!extra.contains("\"" + name + "\"")) {
            json.append(",\"").append(name).append("\":").append(value);
        }
    }

    static String page(String cursor, String... attempts) {
        return "{\"count\":" + attempts.length + ",\"next_cursor\":" + (cursor == null ? "null" : "\"" + cursor + "\"") + ",\"starforce_history\":["
                + String.join(",", attempts) + "]}";
    }

    private static StarforceHistory.Attempt one(String json) {
        NexonStarforce.Page page = NexonStarforce.page(JsonMapper.shared().readTree(page(null, json)), DAY);
        assertThat(page.attempts()).hasSize(1);
        return page.attempts().get(0);
    }

    private static String event(String success, String decrease, String range) {
        return "\"starforce_event_list\":[{\"success_rate\":" + success + ",\"destroy_decrease_rate\":" + decrease
                + ",\"cost_discount_rate\":\"30\",\"plus_value\":null,\"starforce_event_range\":" + range + "}]";
    }

    @Test
    void readsAPlainAttempt() {
        StarforceHistory.Attempt attempt = one(attempt(17, 18, "성공"));
        assertThat(attempt).isEqualTo(new StarforceHistory.Attempt("2026-11-30T12:03:11Z", 17, 18, "success", "no", "no", "no", 0.0, null, "아케인셰이드 샤이닝로드"));
    }

    @Test
    void readsResults() {
        assertThat(one(attempt(17, 17, "실패(유지)")).result()).isEqualTo("keep");
        assertThat(one(attempt(17, 16, "실패(하락)")).result()).isEqualTo("drop");
        assertThat(one(attempt(17, 12, "파괴")).result()).isEqualTo("destroy");
        assertThat(one(attempt(17, 0, "실패(파괴)")).result()).isEqualTo("destroy");
        // 글을 모르면 별 수로 정한다
        assertThat(one(attempt(10, 12, "SUCCESS")).result()).isEqualTo("success");
        assertThat(one(attempt(10, 10, "?")).result()).isEqualTo("keep");
        assertThat(one(attempt(10, 9, "\"\"".replace("\"", ""))).result()).isEqualTo("drop");
    }

    @Test
    void readsFlags() {
        assertThat(one(attempt(15, 15, "실패(유지)", "\"destroy_defence\":\"파괴 방지 적용\"")).guard()).isEqualTo("yes");
        assertThat(one(attempt(15, 15, "실패(유지)", "\"destroy_defence\":null")).guard()).isEqualTo("no");
        assertThat(one(attempt(15, 15, "실패(유지)", "\"destroy_defence\":\"뭔가 새 말\"")).guard()).isEqualTo("unknown");
        assertThat(one(attempt(15, 15, "실패(유지)", "\"destroy_defence\":17")).guard()).isEqualTo("unknown");
        assertThat(one(attempt(15, 16, "성공", "\"starcatch_result\":\"성공\"")).starCatch()).isEqualTo("yes");
        assertThat(one(attempt(15, 16, "성공", "\"starcatch_result\":\"실패\"")).starCatch()).isEqualTo("no");
        assertThat(one(attempt(15, 16, "성공", "\"chance_time\":\"찬스타임 적용\"")).sure()).isEqualTo("yes");
    }

    @Test
    void marksAttemptsThatCannotBeCompared() {
        assertThat(one(attempt(3, 4, "성공", "\"superior_item_flag\":\"슈페리얼 장비\"")).skip()).isEqualTo("superior");
        assertThat(one(attempt(0, 17, "성공", "\"upgrade_item\":\"17성 강화권\"")).skip()).isEqualTo("scroll");
        assertThat(one(attempt(0, 1, "성공", "\"upgrade_item\":\"\"")).skip()).isNull();
        assertThat(one(attempt(17, 17, "실패(유지)", "\"protect_shield\":\"프로텍트 실드 적용\"")).skip()).isEqualTo("shield");
        assertThat(one(attempt(17, 17, "실패(유지)", "\"event_field_flag\":\"파괴 방지 필드 이벤트 적용\"")).skip()).isEqualTo("shield");
        assertThat(one(attempt(17, 17, "실패(유지)", "\"protect_shield\":\"처음 보는 말\"")).skip()).isEqualTo("unknown");
        assertThat(one(attempt(17, 17, "실패(유지)", "\"superior_item_flag\":\"처음 보는 말\"")).skip()).isEqualTo("unknown");
    }

    @Test
    void readsEvents() {
        // 5·10·15성 100%: 그 별에서만
        assertThat(one(attempt(15, 16, "성공", event("\"100\"", "null", "\"5,10,15\""))).sure()).isEqualTo("yes");
        assertThat(one(attempt(16, 17, "성공", event("\"100%\"", "null", "\"5, 10, 15\""))).sure()).isEqualTo("no");
        assertThat(one(attempt(15, 16, "성공", event("100", "null", "\"15\""))).sure()).isEqualTo("yes");
        // 걸리는지 모르거나 뜻을 모르는 값이면 모름
        assertThat(one(attempt(15, 16, "성공", event("\"100\"", "null", "null"))).sure()).isEqualTo("unknown");
        assertThat(one(attempt(15, 16, "성공", event("\"100\"", "null", "\"15성 이하\""))).sure()).isEqualTo("unknown");
        assertThat(one(attempt(15, 16, "성공", event("\"10\"", "null", "\"5,10,15\""))).sure()).isEqualTo("unknown");
        assertThat(one(attempt(15, 16, "성공", event("\"높음\"", "null", "\"5,10,15\""))).sure()).isEqualTo("unknown");
        // 비었거나 0이면 이벤트가 아니다
        assertThat(one(attempt(15, 16, "성공", event("\"0\"", "\"\"", "null"))).sure()).isEqualTo("no");
        // 파괴 확률 감소
        assertThat(one(attempt(17, 17, "실패(유지)", event("null", "\"30\"", "\"15,16,17,18,19,20,21\""))).cut()).isEqualTo(30.0);
        assertThat(one(attempt(22, 22, "실패(유지)", event("null", "\"30\"", "\"15,16,17,18,19,20,21\""))).cut()).isEqualTo(0.0);
        assertThat(one(attempt(17, 17, "실패(유지)", event("null", "\"30%\"", "\"0~21\""))).cut()).isEqualTo(30.0);
        assertThat(one(attempt(17, 17, "실패(유지)", event("null", "\"30\"", "null"))).cut()).isNull();
        assertThat(one(attempt(17, 17, "실패(유지)", event("null", "\"조금\"", "\"0~21\""))).cut()).isNull();
        assertThat(one(attempt(17, 17, "실패(유지)", event("null", "\"130\"", "\"0~21\""))).cut()).isNull();
        // 목록이 아닌 값
        StarforceHistory.Attempt odd = one(attempt(17, 17, "실패(유지)", "\"starforce_event_list\":\"이벤트\""));
        assertThat(odd.sure()).isEqualTo("unknown");
        assertThat(odd.cut()).isNull();
        assertThat(one(attempt(17, 17, "실패(유지)", "\"starforce_event_list\":null")).cut()).isEqualTo(0.0);
    }

    @Test
    void dropsAttemptsWithoutStars() {
        NexonStarforce.Page page = NexonStarforce.page(JsonMapper.shared().readTree(page("next-1",
                attempt(17, 18, "성공"), attempt(31, 32, "성공"), attempt(-1, 0, "성공"), attempt(1, 2, "성공", "\"before_starforce_count\":\"별\""),
                attempt(1, 2, "성공", "\"after_starforce_count\":1.5"), "17", "null", attempt(1, 2, "성공", "\"before_starforce_count\":\"1\""))), DAY);
        assertThat(page.attempts()).hasSize(2);
        assertThat(page.unread()).isEqualTo(6);
        assertThat(page.nextCursor()).isEqualTo("next-1");
    }

    @Test
    void neverPassesOnNamesOfCharacters() {
        assertThat(one(attempt(17, 18, "성공")).toString()).doesNotContain("비밀캐릭터").doesNotContain("스카니아");
    }

    @Test
    void tidiesItemNamesAndDates() {
        StarforceHistory.Attempt attempt = one(attempt(1, 2, "성공", "\"target_item\":\"" + "가".repeat(100) + "\\u0000\\u202e\"", "\"date_create\":\"어제\""));
        assertThat(attempt.item()).isEqualTo("가".repeat(60));
        // 때를 읽지 못하면 받은 날의 낮 12시(한국)
        assertThat(attempt.at()).isEqualTo("2026-11-30T03:00:00Z");
        assertThat(one(attempt(1, 2, "성공", "\"target_item\":17")).item()).isEmpty();
    }

    @Test
    void refusesOddShapes() {
        for (String json : new String[] {"{}", "[]", "\"x\"", "{\"starforce_history\":\"none\"}", "{\"starforce_history\":null}", "{\"error\":{\"name\":\"OPENAPI00005\"}}"}) {
            assertThatThrownBy(() -> NexonStarforce.page(JsonMapper.shared().readTree(json), DAY)).isInstanceOf(IllegalArgumentException.class);
        }
        // 이상한 cursor는 이어 받지 않는다
        assertThat(NexonStarforce.page(JsonMapper.shared().readTree("{\"starforce_history\":[],\"next_cursor\":\"a b\\n\"}"), DAY).nextCursor()).isNull();
        assertThat(NexonStarforce.page(JsonMapper.shared().readTree("{\"starforce_history\":[],\"next_cursor\":17}"), DAY).nextCursor()).isNull();
    }
}
