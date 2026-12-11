package com.my.movierecord.auth.service;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

/**
 * 운영과 같은 MySQL 에서 정리 쿼리(id 조회 + 기본 키 삭제, DATETIME(6) 경계 비교)를 확인한다.
 *
 * <p>Docker 가 없으면 건너뛴다(로컬). CI 에서는 {@code DockerAvailableInCiTest}가 Docker 가 있는지 확인한다.
 * 이미지는 운영 compose 와 같은 버전이다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Testcontainers(disabledWithoutDocker = true)
class RefreshTokenCleanupMySqlTest extends RefreshTokenCleanupTestBase {

    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("spring.datasource.driver-class-name", MYSQL::getDriverClassName);
    }
}
