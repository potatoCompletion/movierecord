package com.my.movierecord.auth.repository;

import com.my.movierecord.auth.domain.RefreshToken;
import com.my.movierecord.auth.service.RefreshTokenCacheService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * family 단위 폐기(조건부 UPDATE)가 이 트랜잭션이 시작된 뒤 다른 트랜잭션이 커밋한 같은 family 의 토큰까지 폐기하는지 본다.
 *
 * <p>테스트 DB(H2)는 기본 격리 수준(READ COMMITTED)으로 둔다. H2 의 REPEATABLE READ 는 UPDATE 도 스냅샷으로 읽어 운영
 * MySQL(InnoDB, UPDATE 는 최신 커밋 기준으로 행을 고름)과 동작이 달라, 여기서 MySQL 의 REPEATABLE READ 를 재현하지 않는다.
 */
@SpringBootTest
@ActiveProfiles("test")
class RefreshTokenFamilyRevokeIsolationTest {

    private static final Long USER_ID = 987_654L;

    @Autowired
    RefreshTokenRepository repository;
    @Autowired
    PlatformTransactionManager transactionManager;

    @MockitoBean
    RefreshTokenCacheService refreshTokenCacheService;

    @AfterEach
    void tearDown() {
        repository.deleteAll(repository.findAll().stream().filter(t -> t.getUserId().equals(USER_ID)).toList());
    }

    @Test
    @DisplayName("조건부 UPDATE 는 트랜잭션 시작 뒤 다른 트랜잭션이 커밋한 같은 family 의 토큰까지 폐기한다")
    void revokeFamilyIfActive_includesRowsCommittedAfterSnapshot() {
        String familyId = UUID.randomUUID().toString();
        String first = save(familyId);

        TransactionTemplate current = new TransactionTemplate(transactionManager);
        TransactionTemplate other = new TransactionTemplate(transactionManager);
        other.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        int[] revoked = new int[1];
        current.executeWithoutResult(status -> {
            // 회전이 처음 토큰을 읽는 것과 같다.
            assertThat(repository.findByTokenHash(first)).isPresent();

            // 다른 트랜잭션(다른 스레드)이 같은 family 에 새 토큰을 넣고 커밋한다.
            CompletableFuture.runAsync(() -> other.executeWithoutResult(s -> save(familyId))).join();

            revoked[0] = repository.revokeFamilyIfActive(familyId, LocalDateTime.now());
        });

        assertThat(revoked[0]).as("조건부 UPDATE 는 두 토큰을 모두 폐기한다").isEqualTo(2);
        List<RefreshToken> tokens = repository.findAll().stream().filter(t -> t.getUserId().equals(USER_ID)).toList();
        assertThat(tokens).hasSize(2).allMatch(RefreshToken::isRevoked);
    }

    private String save(String familyId) {
        String hash = UUID.randomUUID().toString().replace("-", "");
        repository.save(RefreshToken.builder()
                .userId(USER_ID)
                .tokenHash(hash)
                .familyId(familyId)
                .issuedAt(LocalDateTime.now())
                .expiresAt(LocalDateTime.now().plusDays(14))
                .build());
        return hash;
    }
}
