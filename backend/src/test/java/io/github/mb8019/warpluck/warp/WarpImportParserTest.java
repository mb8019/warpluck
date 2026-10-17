package io.github.mb8019.warpluck.warp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;

import io.github.mb8019.warpluck.config.UserFacingException;
import tools.jackson.databind.json.JsonMapper;

class WarpImportParserTest {

    private final WarpImportParser parser = new WarpImportParser(JsonMapper.builder().build());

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

        List<WarpRecord> records = parse(json);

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

        List<WarpRecord> records = parse(json);

        assertThat(records).singleElement().satisfies(record -> {
            assertThat(record.gachaType()).isEqualTo("12");
            assertThat(record.itemId()).isEqualTo("23001");
            assertThat(record.rank()).isEqualTo(5);
            assertThat(record.uid()).isEqualTo("812345678");
        });
    }

    @Test
    void rejectsBrokenOrEmptyFiles() {
        assertThatThrownBy(() -> parse("{not json")).isInstanceOf(UserFacingException.class);
        assertThatThrownBy(() -> parse("{\"hk4e\":[]}")).isInstanceOf(UserFacingException.class);
    }

    private List<WarpRecord> parse(String json) {
        return parser.parse(json.getBytes(StandardCharsets.UTF_8));
    }
}
