package com.my.movierecord.admin.service;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/** 회원 상태 변경의 동시성을 테스트 DB(H2, READ COMMITTED)에서 본다. 같은 검사를 MySQL 에서는 {@code AdminUserStatusRaceMySqlTest}가 돌린다. */
@SpringBootTest
@ActiveProfiles("test")
class AdminUserStatusRaceTest extends AdminUserStatusRaceTestBase {
}
