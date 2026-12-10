package com.my.movierecord.auth.repository;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationState;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Flyway V3({@code refresh_tokens.user_id} 인덱스)가 적용됐는지 실제 스키마의 JDBC 메타데이터로 확인한다.
 *
 * <p>Hibernate {@code ddl-auto=validate}는 테이블·컬럼만 검사하고 인덱스는 검사하지 않으므로, 엔티티의
 * {@code @Index} 표시만으로는 마이그레이션 누락이 드러나지 않는다. 그래서 여기서 직접 본다. H2(MODE=MySQL)와
 * MySQL(Testcontainers) 하위 클래스가 같은 검사를 돌린다.
 */
abstract class RefreshTokenUserIndexMigrationTestBase {

    static final String USER_INDEX = "idx_refresh_token_user";

    @Autowired
    Flyway flyway;
    @Autowired
    DataSource dataSource;

    @Test
    @DisplayName("Flyway V3 가 성공 상태로 적용된다")
    void v3AppliedSuccessfully() {
        MigrationInfo v3 = Arrays.stream(flyway.info().applied())
                .filter(info -> info.getVersion() != null && "3".equals(info.getVersion().getVersion()))
                .findFirst()
                .orElse(null);

        assertThat(v3).as("flyway_schema_history 의 version 3").isNotNull();
        assertThat(v3.getState()).isEqualTo(MigrationState.SUCCESS);
    }

    @Test
    @DisplayName("refresh_tokens 에 user_id 단일 컬럼 인덱스 idx_refresh_token_user 가 있다")
    void userIdIndexExists() throws SQLException {
        assertThat(refreshTokenIndexes()).containsEntry(USER_INDEX, List.of("user_id"));
    }

    @Test
    @DisplayName("user_id 로 시작하는 인덱스는 idx_refresh_token_user 하나뿐이다(중복 인덱스 없음)")
    void noDuplicateUserIdIndex() throws SQLException {
        List<String> startingWithUserId = refreshTokenIndexes().entrySet().stream()
                .filter(e -> e.getValue().get(0).equals("user_id"))
                .map(Map.Entry::getKey)
                .toList();

        assertThat(startingWithUserId).containsExactly(USER_INDEX);
    }

    /** refresh_tokens 의 인덱스 이름(소문자) → 컬럼 목록(순서대로, 소문자). */
    Map<String, List<String>> refreshTokenIndexes() throws SQLException {
        Map<String, List<String>> indexes = new TreeMap<>();
        try (Connection connection = dataSource.getConnection()) {
            DatabaseMetaData meta = connection.getMetaData();
            String table = meta.storesUpperCaseIdentifiers() ? "REFRESH_TOKENS" : "refresh_tokens";
            try (ResultSet rs = meta.getIndexInfo(connection.getCatalog(), null, table, false, false)) {
                while (rs.next()) {
                    String indexName = rs.getString("INDEX_NAME");
                    String columnName = rs.getString("COLUMN_NAME");
                    if (indexName == null || columnName == null) {
                        continue; // tableIndexStatistic 행
                    }
                    int position = rs.getShort("ORDINAL_POSITION");
                    List<String> columns = indexes.computeIfAbsent(indexName.toLowerCase(Locale.ROOT), k -> new ArrayList<>());
                    while (columns.size() < position) {
                        columns.add(null);
                    }
                    columns.set(position - 1, columnName.toLowerCase(Locale.ROOT));
                }
            }
        }
        return indexes;
    }
}
