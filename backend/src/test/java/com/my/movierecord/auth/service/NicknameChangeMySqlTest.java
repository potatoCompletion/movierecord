package com.my.movierecord.auth.service;

import com.my.movierecord.auth.exception.NicknameAlreadyExistsException;
import com.my.movierecord.config.JpaAuditingConfig;
import com.my.movierecord.config.PasswordEncoderConfig;
import org.junit.jupiter.api.Test;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 운영과 같은 MySQL 에서 닉네임 UNIQUE 위반을 중복으로 알아보는지 확인한다.
 *
 * <p>Docker 가 없으면 건너뛴다(로컬). CI 에서는 {@code DockerAvailableInCiTest}가 Docker 가 있는지 확인한다.
 * 이미지는 운영 compose 와 같은 버전이다.
 */
@DataJpaTest
@ActiveProfiles("test")
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({NicknameChangeService.class, UserService.class, NewUserSaver.class, PasswordEncoderConfig.class,
        JpaAuditingConfig.class})
@Testcontainers(disabledWithoutDocker = true)
class NicknameChangeMySqlTest extends NicknameChangeTestBase {

    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("spring.datasource.driver-class-name", MYSQL::getDriverClassName);
    }

    /** 컬럼 콜레이션이 대소문자를 구분하지 않으므로 대소문자만 다른 남의 닉네임도 중복이다. */
    @Test
    void 대소문자만_다른_남의_닉네임도_중복_예외다() {
        assertThatThrownBy(() -> nicknameChangeService.change(me.getId(), "NC_Taken"))
                .isInstanceOf(NicknameAlreadyExistsException.class);
    }
}
