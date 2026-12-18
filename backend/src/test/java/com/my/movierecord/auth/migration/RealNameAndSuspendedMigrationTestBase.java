package com.my.movierecord.auth.migration;

import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Flyway V4(실명 파기, {@code WITHDRAWN} → {@code SUSPENDED})가 깨끗한 DB 와 V3 까지 적용된 DB(운영과 같은 상태: V1 baseline 위의 V2·V3)
 * 모두에서 적용되는지 본다. 스프링 컨텍스트 없이 Flyway 를 직접 돌린다. 테스트마다 스키마를 비우고(clean) 다시 만든다.
 */
abstract class RealNameAndSuspendedMigrationTestBase {

    private Flyway latest;
    private Flyway untilV3;
    private JdbcTemplate jdbc;

    /** 테스트마다 같은 DB 를 쓴다. clean 으로 비운다. */
    abstract DataSource dataSource();

    @BeforeEach
    void cleanSchema() {
        latest = flyway(MigrationVersion.LATEST);
        untilV3 = flyway(MigrationVersion.fromVersion("3"));
        jdbc = new JdbcTemplate(dataSource());
        latest.clean();
    }

    @Test
    @DisplayName("깨끗한 DB 에 V1~V4 가 적용되고 full_name 은 NULL 을 허용한다")
    void cleanDatabase() {
        latest.migrate();

        assertThat(latest.info().current().getVersion().getVersion()).isEqualTo("4");
        // 실명 없이(엔티티가 쓰는 컬럼만으로) 가입 행을 넣을 수 있다.
        jdbc.update("insert into users (username, password, nickname, status, role, created_at)"
                + " values ('m_new', '{noop}x', '관객_10001', 'PENDING', 'ROLE_USER', CURRENT_TIMESTAMP)");
        assertThat(jdbc.queryForObject("select full_name from users where username = 'm_new'", String.class)).isNull();
    }

    @Test
    @DisplayName("V3 상태의 DB: 실명을 모두 지우고 WITHDRAWN 만 SUSPENDED 로 바꾼다. 다른 행·기록은 그대로다")
    void fromV3State() {
        untilV3.migrate();
        insertUser(1, "m_active", "실명하나", "ACTIVE");
        insertUser(2, "m_pending", "실명둘", "PENDING");
        insertUser(3, "m_gone", "실명셋", "WITHDRAWN");
        jdbc.update("insert into watch_record (title, watched_date, immersion, story, taste, rating, user_id, created_at, updated_at)"
                + " values ('기록', DATE '2026-03-01', 'GOOD', 'CONVINCING', 'MATCH', 4.5, 3, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");

        latest.migrate();

        List<Map<String, Object>> rows = jdbc.queryForList("select id, full_name, status from users order by id");
        assertThat(rows).extracting(row -> row.get(nameOf(row, "full_name"))).containsOnlyNulls();
        assertThat(rows).extracting(row -> String.valueOf(row.get(nameOf(row, "status"))))
                .containsExactly("ACTIVE", "PENDING", "SUSPENDED");
        assertThat(jdbc.queryForObject("select count(*) from watch_record where user_id = 3", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from users where status = 'WITHDRAWN'", Integer.class)).isZero();
    }

    private void insertUser(long id, String username, String fullName, String status) {
        jdbc.update("insert into users (id, username, password, full_name, nickname, status, role, created_at)"
                + " values (?, ?, '{noop}x', ?, ?, ?, 'ROLE_USER', CURRENT_TIMESTAMP)", id, username, fullName, "닉_" + username, status);
    }

    /** H2 는 컬럼 이름을 대문자로, MySQL 은 소문자로 준다. */
    private static String nameOf(Map<String, Object> row, String column) {
        return row.keySet().stream().filter(key -> key.equalsIgnoreCase(column)).findFirst().orElseThrow();
    }

    private Flyway flyway(MigrationVersion target) {
        return Flyway.configure()
                .dataSource(dataSource())
                .locations("classpath:db/migration")
                .target(target)
                .cleanDisabled(false)
                .load();
    }
}
