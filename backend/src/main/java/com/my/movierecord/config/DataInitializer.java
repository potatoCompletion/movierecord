package com.my.movierecord.config;

import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.enums.UserStatus;
import com.my.movierecord.auth.repository.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * local 프로필 기동 시 관리자 계정을 시딩한다.
 * 비밀번호는 {@code app.seed.admin-password}(local 프로필에서 {@code LOCAL_ADMIN_PASSWORD} 로 채움)로 받는다.
 * 값이 없으면 경고만 남기고 건너뛰며, 이미 존재하면 다시 만들지 않는다.
 */
@Slf4j
@Component
@Profile("local")
public class DataInitializer implements ApplicationRunner {

    static final String ADMIN_USERNAME = "admin";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final String adminPassword;

    public DataInitializer(UserRepository userRepository,
                           PasswordEncoder passwordEncoder,
                           @Value("${app.seed.admin-password:}") String adminPassword) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.adminPassword = adminPassword;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (adminPassword == null || adminPassword.isBlank()) {
            log.warn("LOCAL_ADMIN_PASSWORD 미설정. 로컬 admin 계정 시딩을 건너뜁니다.");
            return;
        }
        if (userRepository.existsByUsername(ADMIN_USERNAME)) {
            return;
        }
        userRepository.save(User.builder()
                .username(ADMIN_USERNAME)
                .password(passwordEncoder.encode(adminPassword))
                .name("관리자")
                .status(UserStatus.ACTIVE)
                .role("ROLE_ADMIN")
                .build());
        log.info("로컬 admin 계정을 생성했습니다.");
    }
}
