package io.github.mb8019.warpluck.store;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

@ExtendWith(OutputCaptureExtension.class)
class SavedUidReportTest {

    private static SavedUidReport report(String url) throws IOException {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(url, "sa", "");
        JdbcClient jdbc = JdbcClient.create(dataSource);
        jdbc.sql(Files.readString(Path.of("src/main/resources/db/migration/V1__gacha_records.sql"), StandardCharsets.UTF_8)).update();
        return new SavedUidReport(jdbc, dataSource);
    }

    @Test
    void countsSavedUidsPerGameAndWarnsWhenTheyLiveInMemory(CapturedOutput output) throws IOException {
        SavedUidReport report = report("jdbc:h2:mem:uids-" + UUID.randomUUID() + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        assertThat(report.counts()).isEqualTo("none");

        report.report();
        assertThat(output.getAll()).contains("saved uids: none (h2-memory)").contains("lost on every restart");
    }

    @Test
    void reportsCountsFromTheDatabase(CapturedOutput output, @org.junit.jupiter.api.io.TempDir Path dir) throws IOException {
        String url = "jdbc:h2:file:" + dir.resolve("db") + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE";
        SavedUidReport report = report(url);
        JdbcClient jdbc = JdbcClient.create(new DriverManagerDataSource(url, "sa", ""));
        for (String[] row : new String[][] {{"genshin", "812345678"}, {"genshin", "812345679"}, {"starrail", "800123456"}}) {
            jdbc.sql("insert into player (game, uid, full_history, updated_at) values (:g, :u, false, current_timestamp)")
                    .param("g", row[0]).param("u", row[1]).update();
        }
        assertThat(report.counts()).isEqualTo("genshin 2, starrail 1");
        assertThat(report.storage()).isEqualTo("h2");

        report.report();
        assertThat(output.getAll()).contains("saved uids: genshin 2, starrail 1 (h2)").doesNotContain("lost on every restart");
    }
}
