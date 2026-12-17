package com.my.movierecord.auth.service;

import com.my.movierecord.config.JpaAuditingConfig;
import com.my.movierecord.config.PasswordEncoderConfig;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 닉네임 변경을 테스트 DB(H2, MODE=MySQL)에서 본다. 같은 검사를 MySQL 에서는 {@code NicknameChangeMySqlTest}가 돌린다. */
@DataJpaTest
@ActiveProfiles("test")
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({NicknameChangeService.class, UserService.class, NewUserSaver.class, PasswordEncoderConfig.class,
        JpaAuditingConfig.class})
class NicknameChangeIntegrationTest extends NicknameChangeTestBase {
}
