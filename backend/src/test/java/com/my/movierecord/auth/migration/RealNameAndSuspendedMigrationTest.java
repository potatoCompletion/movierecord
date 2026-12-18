package com.my.movierecord.auth.migration;

import javax.sql.DataSource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** 로컬·테스트와 같은 H2(MODE=MySQL)에서 V4 를 확인한다. 다른 테스트와 겹치지 않는 메모리 DB 를 쓴다. */
class RealNameAndSuspendedMigrationTest extends RealNameAndSuspendedMigrationTestBase {

    private static final DataSource DATA_SOURCE = new DriverManagerDataSource(
            "jdbc:h2:mem:v4_migration;MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");

    @Override
    DataSource dataSource() {
        return DATA_SOURCE;
    }
}
