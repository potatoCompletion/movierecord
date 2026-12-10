package com.my.movierecord.auth.repository;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 운영과 같은 MySQL 에서 V3 적용을 확인한다. H2 는 MySQL 의 인덱스 처리(FK 보조 인덱스 자동 생성 등)를 재현하지 않으므로
 * 운영 DDL 이 실제로 통하는지는 여기서 본다.
 *
 * <p>Docker 가 없으면 건너뛴다(로컬). CI 에서는 {@code DockerAvailableInCiTest}가 Docker 가 있는지 확인한다.
 * 이미지는 운영 compose 와 같은 버전이다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Testcontainers(disabledWithoutDocker = true)
class RefreshTokenUserIndexMySqlMigrationTest extends RefreshTokenUserIndexMigrationTestBase {

    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("spring.datasource.driver-class-name", MYSQL::getDriverClassName);
    }

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("사용자 단위 폐기 UPDATE 의 후보 인덱스에 idx_refresh_token_user 가 잡힌다")
    void revokeAllOfUserCanUseUserIndex() {
        List<Map<String, Object>> plan = jdbcTemplate.queryForList(
                "EXPLAIN UPDATE refresh_tokens SET revoked_at = NOW(6) WHERE user_id = ? AND revoked_at IS NULL", 1L);

        assertThat(plan).hasSize(1);
        assertThat(String.valueOf(plan.get(0).get("possible_keys"))).contains(USER_INDEX);
    }
}
