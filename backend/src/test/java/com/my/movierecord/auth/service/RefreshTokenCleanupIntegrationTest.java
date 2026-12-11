package com.my.movierecord.auth.service;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/** 만료된 리프레시 토큰 행 정리를 테스트 DB(H2, MODE=MySQL)에서 본다. 같은 검사를 MySQL 에서는 {@code RefreshTokenCleanupMySqlTest}가 돌린다. */
@SpringBootTest
@ActiveProfiles("test")
class RefreshTokenCleanupIntegrationTest extends RefreshTokenCleanupTestBase {
}
