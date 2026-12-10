package com.my.movierecord.auth.repository;

import com.my.movierecord.auth.domain.RefreshToken;
import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.dto.TokenPair;
import com.my.movierecord.auth.enums.UserStatus;
import com.my.movierecord.auth.exception.InvalidRefreshTokenException;
import com.my.movierecord.auth.service.TokenService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 운영과 같은 MySQL(InnoDB, 기본 격리 수준 REPEATABLE READ)에서 리프레시 토큰 폐기가 최신 커밋 기준으로 되는지 본다.
 * H2 는 REPEATABLE READ 의 UPDATE 동작이 InnoDB 와 달라 여기서만 확인할 수 있다.
 *
 * <p>Docker 가 없으면 건너뛴다(로컬). CI 에서는 {@code DockerAvailableInCiTest}가 Docker 가 있는지 확인해, 이 테스트가 조용히
 * 건너뛰어지지 않게 한다. 이미지는 운영 compose 와 같은 버전이다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Testcontainers(disabledWithoutDocker = true)
class RefreshTokenMySqlRevokeTest {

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
    RefreshTokenRepository repository;
    @Autowired
    UserRepository userRepository;
    @Autowired
    TokenService tokenService;
    @Autowired
    PlatformTransactionManager transactionManager;

    private final List<Long> userIds = new ArrayList<>();

    @AfterEach
    void tearDown() {
        repository.deleteAll(repository.findAll().stream().filter(t -> userIds.contains(t.getUserId())).toList());
        userRepository.deleteAllById(userIds);
        userIds.clear();
    }

    @Test
    @DisplayName("REPEATABLE READ 에서 조건부 UPDATE 는 스냅샷 뒤에 다른 트랜잭션이 커밋한 같은 family 의 토큰까지 폐기한다")
    void revokeFamilyIfActive_usesLatestCommittedRows() {
        Long userId = createUser("mysql-snapshot").getId();
        String familyId = UUID.randomUUID().toString();
        String first = save(userId, familyId);

        TransactionTemplate current = new TransactionTemplate(transactionManager);
        current.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        TransactionTemplate other = new TransactionTemplate(transactionManager);
        other.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        int[] seenBySelect = new int[1];
        int[] revoked = new int[1];
        current.executeWithoutResult(status -> {
            // 스냅샷을 만든다(재발급이 처음 토큰을 읽는 것과 같다).
            assertThat(repository.findByTokenHash(first)).isPresent();

            // 다른 트랜잭션(다른 스레드)이 같은 family 에 새 토큰을 넣고 커밋한다.
            CompletableFuture.runAsync(() -> other.executeWithoutResult(s -> save(userId, familyId))).join();

            seenBySelect[0] = (int) repository.findAll().stream()
                    .filter(t -> t.getFamilyId().equals(familyId) && !t.isRevoked()).count();
            revoked[0] = repository.revokeFamilyIfActive(familyId, LocalDateTime.now());
        });

        assertThat(seenBySelect[0]).as("대조군: 일반 조회는 스냅샷이라 나중에 커밋된 토큰을 보지 못한다").isEqualTo(1);
        assertThat(revoked[0]).as("조건부 UPDATE 는 두 토큰을 모두 폐기한다").isEqualTo(2);
        assertThat(repository.findAll().stream().filter(t -> t.getFamilyId().equals(familyId)))
                .hasSize(2).allMatch(RefreshToken::isRevoked);
    }

    @RepeatedTest(5)
    @DisplayName("같은 토큰으로 동시 재발급하면 하나만 성공하고, family 전체(승자가 받은 새 토큰 포함)가 폐기된다")
    void concurrentRefresh_revokesWholeFamily() throws Exception {
        User user = createUser("mysql-race-" + UUID.randomUUID().toString().substring(0, 8));
        TokenPair initial = tokenService.issueTokenPair(user);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<TokenPair>> futures = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                go.await();
                return tokenService.refresh(initial.refreshToken());
            }));
        }
        ready.await();
        go.countDown();

        int success = 0;
        for (Future<TokenPair> future : futures) {
            try {
                future.get();
                success++;
            } catch (ExecutionException e) {
                assertThat(e.getCause()).isInstanceOf(InvalidRefreshTokenException.class);
            }
        }
        pool.shutdownNow();

        assertThat(success).isEqualTo(1);
        assertThat(repository.findAll().stream().filter(t -> t.getUserId().equals(user.getId())))
                .hasSize(2).allMatch(RefreshToken::isRevoked);
    }

    private User createUser(String username) {
        User user = userRepository.save(User.builder()
                .username(username)
                .password("{noop}pw")
                .name("마이에스큐엘")
                .nickname(username)
                .status(UserStatus.ACTIVE)
                .role("ROLE_USER")
                .build());
        userIds.add(user.getId());
        return user;
    }

    private String save(Long userId, String familyId) {
        String hash = UUID.randomUUID().toString().replace("-", "") + UUID.randomUUID().toString().replace("-", "");
        repository.save(RefreshToken.builder()
                .userId(userId)
                .tokenHash(hash)
                .familyId(familyId)
                .issuedAt(LocalDateTime.now())
                .expiresAt(LocalDateTime.now().plusDays(14))
                .build());
        return hash;
    }
}
