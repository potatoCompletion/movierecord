package com.my.movierecord.auth.repository;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/** 로컬·테스트와 같은 H2(MODE=MySQL)에서 V3 적용을 확인한다. */
@SpringBootTest
@ActiveProfiles("test")
class RefreshTokenUserIndexMigrationTest extends RefreshTokenUserIndexMigrationTestBase {
}
