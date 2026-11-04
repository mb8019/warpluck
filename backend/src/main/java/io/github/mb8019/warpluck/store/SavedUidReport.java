package io.github.mb8019.warpluck.store;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 서버가 켜질 때 저장된 UID 수와 기록을 어디에 두는지 로그에 한 줄 남긴다.
 * 다시 켠 뒤 UID가 사라진 것 같을 때 로그만 보고 원인을 가를 수 있게 한다:
 * <ul>
 * <li>"saved uids: genshin 3, starrail 2, ... (postgresql)" — DB에 그대로 있다
 * <li>수가 0이면 DB(볼륨)가 비었다: 다른 서버에 저장했거나 볼륨이 새로 만들어졌다
 * <li>메모리 DB(H2)로 켜졌으면 경고: 이 설정으로는 다시 켤 때마다 저장한 UID가 사라진다 (SPRING_DATASOURCE_URL이 빠졌다)
 * </ul>
 * 접속 주소의 사용자·비밀번호는 남기지 않는다.
 */
@Component
public class SavedUidReport {

    private static final Logger log = LoggerFactory.getLogger(SavedUidReport.class);

    private final JdbcClient jdbc;
    private final DataSource dataSource;

    public SavedUidReport(JdbcClient jdbc, DataSource dataSource) {
        this.jdbc = jdbc;
        this.dataSource = dataSource;
    }

    /** 저장한 곳의 종류: postgresql, h2 (메모리면 h2-memory). 알 수 없으면 unknown */
    String storage() {
        try (Connection connection = dataSource.getConnection()) {
            String url = connection.getMetaData().getURL().toLowerCase(Locale.ROOT);
            if (url.startsWith("jdbc:h2:mem:")) {
                return "h2-memory";
            }
            if (url.startsWith("jdbc:h2:")) {
                return "h2";
            }
            return url.startsWith("jdbc:postgresql:") ? "postgresql" : "unknown";
        } catch (SQLException e) {
            return "unknown";
        }
    }

    /** "genshin 3, starrail 2" (저장한 UID가 없으면 "none") */
    String counts() {
        List<String> rows = jdbc.sql("select game, count(*) as n from player group by game order by game")
                .query((rs, i) -> rs.getString("game") + " " + rs.getLong("n"))
                .list();
        return rows.isEmpty() ? "none" : String.join(", ", rows);
    }

    @EventListener(ApplicationReadyEvent.class)
    void report() {
        String storage = storage();
        try {
            log.info("saved uids: {} ({})", counts(), storage);
        } catch (DataAccessException e) {
            log.warn("saved uids: could not count ({}, {})", storage, e.getClass().getSimpleName());
        }
        if ("h2-memory".equals(storage)) {
            log.warn("saved uids are kept in memory only and are lost on every restart: set SPRING_DATASOURCE_URL to the PostgreSQL database "
                    + "(docker compose sets it for you)");
        }
    }
}
