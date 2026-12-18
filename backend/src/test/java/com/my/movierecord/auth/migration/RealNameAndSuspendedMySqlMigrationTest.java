package com.my.movierecord.auth.migration;

import javax.sql.DataSource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

/**
 * 운영과 같은 MySQL 에서 V4 를 확인한다({@code ALTER TABLE ... MODIFY}가 실제로 통하는지). Docker 가 없으면 건너뛴다(로컬).
 * CI 에서는 {@code DockerAvailableInCiTest}가 Docker 가 있는지 확인한다. 이미지는 운영 compose 와 같은 버전이다.
 */
@Testcontainers(disabledWithoutDocker = true)
class RealNameAndSuspendedMySqlMigrationTest extends RealNameAndSuspendedMigrationTestBase {

    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4");

    @Override
    DataSource dataSource() {
        return new DriverManagerDataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
    }
}
