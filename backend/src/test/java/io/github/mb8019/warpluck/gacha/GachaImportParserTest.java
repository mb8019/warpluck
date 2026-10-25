package io.github.mb8019.warpluck.gacha;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;

import io.github.mb8019.warpluck.config.UserFacingException;
import io.github.mb8019.warpluck.game.Game;
import tools.jackson.databind.json.JsonMapper;

class GachaImportParserTest {

    private final GachaImportParser parser = new GachaImportParser(JsonMapper.builder().build());

    @Test
    void readsUigfV4HkrpgAccounts() {
        String json = """
                {"info":{"export_app":"test","version":"v4.0"},
                 "hkrpg":[{"uid":"812345678","timezone":8,"lang":"ko-kr","list":[
                   {"gacha_id":"2001","gacha_type":"11","item_id":"1302","count":"1","time":"2026-05-01 12:00:00",
                    "name":"픽업","item_type":"캐릭터","rank_type":"5","id":"1700000000000000002"},
                   {"gacha_id":"2001","gacha_type":"11","item_id":"20000","count":"1","time":"2026-05-01 12:00:00",
                    "name":"광추","item_type":"광추","rank_type":"3","id":"1700000000000000001"}]}]}
                """;

        List<GachaRecord> records = parse(json);

        assertThat(records).hasSize(2);
        assertThat(records.getFirst().uid()).isEqualTo("812345678");
        assertThat(records.getFirst().rank()).isEqualTo(5);
        assertThat(records.getFirst().gachaType()).isEqualTo("11");
    }

    @Test
    void readsSrgfWithNumericFields() {
        String json = """
                {"info":{"uid":"812345678","srgf_version":"v1.0"},
                 "list":[{"gacha_id":2001,"gacha_type":12,"item_id":23001,"time":"2026-05-01 12:00:00",
                          "name":"광추","item_type":"광추","rank_type":5,"id":"1700000000000000003"}]}
                """;

        List<GachaRecord> records = parse(json);

        assertThat(records).singleElement().satisfies(record -> {
            assertThat(record.gachaType()).isEqualTo("12");
            assertThat(record.itemId()).isEqualTo("23001");
            assertThat(record.rank()).isEqualTo(5);
            assertThat(record.uid()).isEqualTo("812345678");
        });
    }

    @Test
    void readsGenshinFromUigfV4AndLegacyV3() {
        String v4 = """
                {"info":{"version":"v4.0"},
                 "hk4e":[{"uid":"812345678","timezone":8,"lang":"ko-kr","list":[
                   {"gacha_type":"400","uigf_gacha_type":"301","item_id":"","count":"1","time":"2026-05-01 12:00:00",
                    "name":"다이루크","item_type":"캐릭터","rank_type":"5","id":"1700000000000000002"}]}],
                 "hkrpg":[{"uid":"800000000","list":[{"gacha_type":"11","id":"1","rank_type":"5"}]}]}
                """;
        String v3 = """
                {"info":{"uid":"812345678","lang":"ko-kr","uigf_version":"v3.0"},
                 "list":[{"gacha_type":"301","uigf_gacha_type":"301","name":"각청","rank_type":"5","id":"1700000000000000003"}]}
                """;

        assertThat(parse(Game.GENSHIN, v4)).singleElement().satisfies(record -> {
            assertThat(record.gachaType()).isEqualTo("400");
            assertThat(record.uid()).isEqualTo("812345678");
            assertThat(record.name()).isEqualTo("다이루크");
        });
        assertThat(parse(Game.GENSHIN, v3)).extracting(GachaRecord::uid).containsExactly("812345678");
    }

    @Test
    void readsZenlessFromUigfV4AndGroupsDetailedBannerNumbers() {
        String v4 = """
                {"info":{"version":"v4.0"},
                 "nap":[{"uid":"1300000001","list":[
                   {"gacha_type":"2001","item_id":"1181","name":"그레이스","rank_type":"4","id":"1700000000000000004"}]}]}
                """;

        assertThat(parse(Game.ZZZ, v4)).singleElement().satisfies(record -> {
            assertThat(record.gachaType()).isEqualTo("2");
            assertThat(record.rank()).isEqualTo(4);
        });
    }

    @Test
    void readsNewerChannelsFromExportedFiles() {
        // 다른 도구가 내보낸 파일에 든 젠레스 재개봉 채널(102·103)과 스타레일 콜라보 워프(21·22)도 분석 대상이다
        String nap = """
                {"info":{"version":"v4.0"},
                 "nap":[{"uid":"1300000001","list":[
                   {"gacha_type":"102","item_id":"1191","name":"엘렌","rank_type":"4","id":"1700000000000000001"},
                   {"gacha_type":"103","item_id":"14119","name":"딥 씨 비지터","rank_type":"4","id":"1700000000000000002"}]}]}
                """;
        String hkrpg = """
                {"info":{"version":"v4.0"},
                 "hkrpg":[{"uid":"800000000","list":[
                   {"gacha_type":"21","item_id":"1014","name":"세이버","rank_type":"5","id":"1700000000000000003"},
                   {"gacha_type":"22","item_id":"23041","name":"광추","rank_type":"5","id":"1700000000000000004"}]}]}
                """;

        // 원신 Lightrace 기원: 기록 API 값(500)이든 op_gacha_type(5001)을 쓴 파일이든 묶음 기원으로 센다
        String hk4e = """
                {"info":{"version":"v4.0"},
                 "hk4e":[{"uid":"812345678","lang":"ko-kr","list":[
                   {"gacha_type":"500","op_gacha_type":"5001","item_id":"","name":"야에 미코","rank_type":"5","id":"1700000000000000005"},
                   {"gacha_type":"5001","item_id":"","name":"사이노","rank_type":"5","id":"1700000000000000006"}]}]}
                """;

        assertThat(parse(Game.ZZZ, nap)).extracting(GachaRecord::gachaType).containsExactly("102", "103");
        assertThat(parse(Game.GENSHIN, hk4e)).extracting(record -> Game.GENSHIN.bannerOf(record.gachaType()).orElseThrow().key())
                .containsExactly("CHRONICLED", "CHRONICLED");
        assertThat(parse(Game.STAR_RAIL, hkrpg)).extracting(GachaRecord::gachaType).containsExactly("21", "22");
        assertThat(Game.ZZZ.bannerOf("102")).map(banner -> banner.key()).contains("AGENT_RESCREENING");
        assertThat(Game.STAR_RAIL.bannerOf("22")).map(banner -> banner.key()).contains("COLLAB_LIGHT_CONE");
    }

    @Test
    void rejectsFileOfAnotherGame() {
        String srgf = """
                {"info":{"uid":"812345678","srgf_version":"v1.0"},"list":[{"gacha_type":"11","id":"1","rank_type":"5"}]}
                """;

        assertThatThrownBy(() -> parse(Game.GENSHIN, srgf))
                .isInstanceOf(UserFacingException.class)
                .hasMessage("붕괴: 스타레일 기록 파일이에요. 위에서 붕괴: 스타레일을 고른 뒤 다시 올려 주세요.");
    }

    @Test
    void rejectsBrokenOrEmptyFiles() {
        assertThatThrownBy(() -> parse("{not json")).isInstanceOf(UserFacingException.class);
        assertThatThrownBy(() -> parse("{\"hk4e\":[]}")).isInstanceOf(UserFacingException.class);
    }

    @Test
    void rejectsFileWithSeveralAccounts() {
        String json = """
                {"info":{"version":"v4.0"},"hkrpg":[
                  {"uid":"800000001","list":[{"gacha_type":"11","id":"1","rank_type":"5","item_id":"1302"}]},
                  {"uid":"800000002","list":[{"gacha_type":"11","id":"2","rank_type":"3","item_id":"20000"}]}]}
                """;

        assertThatThrownBy(() -> parse(json))
                .isInstanceOf(UserFacingException.class)
                .hasMessageContaining("계정이 2개")
                .hasMessageContaining("800000001, 800000002");
    }

    @Test
    void rejectsRecordsWithoutUsableRank() {
        for (String rank : List.of("", "\"rank_type\":\"\",", "\"rank_type\":\"x\",", "\"rank_type\":null,", "\"rank_type\":\"5.5\",")) {
            String json = """
                    {"info":{"uid":"812345678","srgf_version":"v1.0"},
                     "list":[{%s"gacha_type":"11","id":"1700000000000000001","item_id":"1302"}]}
                    """.formatted(rank);

            assertThatThrownBy(() -> parse(json)).as(rank)
                    .isInstanceOf(UserFacingException.class)
                    .hasMessageContaining("rank_type");
        }
    }

    @Test
    void acceptsRanksWrittenAsWholeDecimals() {
        String json = """
                {"info":{"uid":"812345678","srgf_version":"v1.0"},
                 "list":[{"gacha_type":"11","id":"1","rank_type":" 5 "},{"gacha_type":"11","id":"2","rank_type":"5.0"},
                         {"gacha_type":"11","id":"3","rank_type":4.0}]}
                """;

        assertThat(parse(json)).extracting(GachaRecord::rank).containsExactly(5, 5, 4);
    }

    @Test
    void rejectsTooManyRecords() {
        StringBuilder list = new StringBuilder();
        for (int i = 0; i <= GachaImportParser.MAX_RECORDS; i++) {
            list.append(i == 0 ? "" : ",").append("{\"gacha_type\":\"11\",\"id\":\"").append(1_000_000 + i).append("\",\"rank_type\":\"3\"}");
        }
        String json = "{\"info\":{\"uid\":\"812345678\",\"srgf_version\":\"v1.0\"},\"list\":[" + list + "]}";

        assertThatThrownBy(() -> parse(json))
                .isInstanceOf(UserFacingException.class)
                .hasMessageContaining("너무 많아요");
    }

    @Test
    void rejectsGenshinNamesInOtherLanguagesWhenItemIdIsMissing() {
        String template = """
                {"info":{"uid":"812345678","uigf_version":"v3.0","lang":"%s"},
                 "list":[{"gacha_type":"301","id":"1","rank_type":"5","item_id":"%s","name":"迪卢克"}]}
                """;

        assertThatThrownBy(() -> parse(Game.GENSHIN, template.formatted("zh-cn", "")))
                .isInstanceOf(UserFacingException.class)
                .hasMessageContaining("zh-cn");
        // id가 있거나 한국어·영어 이름이면 판정할 수 있다
        assertThat(parse(Game.GENSHIN, template.formatted("zh-cn", "10000016"))).hasSize(1);
        assertThat(parse(Game.GENSHIN, template.formatted("en-us", ""))).hasSize(1);
        assertThat(parse(Game.GENSHIN, template.formatted("ko-kr", ""))).hasSize(1);
    }

    @Test
    void rejectsObjectOrArrayValuesWithKoreanMessage() {
        String json = """
                {"info":{"uid":"812345678","srgf_version":"v1.0"},
                 "list":[{"gacha_type":"11","id":"1","rank_type":"5","name":{"ko":"히메코"}}]}
                """;

        assertThatThrownBy(() -> parse(json))
                .isInstanceOf(UserFacingException.class)
                .hasMessageContaining("name");
    }

    @Test
    void keepsTheFirstOfDuplicateRecords() {
        String record = "{\"gacha_type\":\"11\",\"id\":\"1700000000000000001\",\"rank_type\":\"5\",\"item_id\":\"1302\"}";
        String json = "{\"info\":{\"uid\":\"812345678\",\"srgf_version\":\"v1.0\"},\"list\":[" + record + "," + record + "]}";

        assertThat(parse(json)).hasSize(1);
    }

    @Test
    void rejectsFilesWithoutAnyAnalyzableBanner() {
        String json = """
                {"info":{"uid":"812345678","srgf_version":"v1.0"},
                 "list":[{"gacha_type":"98","id":"1","rank_type":"5"},{"gacha_type":"99","id":"2","rank_type":"3"}]}
                """;

        assertThatThrownBy(() -> parse(json))
                .isInstanceOf(UserFacingException.class)
                .hasMessageContaining("기록을 찾지 못했어요");
    }

    private List<GachaRecord> parse(String json) {
        return parse(Game.STAR_RAIL, json);
    }

    private List<GachaRecord> parse(Game game, String json) {
        return parser.parse(game, json.getBytes(StandardCharsets.UTF_8));
    }
}
