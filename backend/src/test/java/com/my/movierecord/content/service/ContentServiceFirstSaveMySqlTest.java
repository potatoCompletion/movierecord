package com.my.movierecord.content.service;

import com.my.movierecord.movie.domain.Content;
import com.my.movierecord.movie.domain.ContentId;
import com.my.movierecord.movie.repository.ContentRepository;
import com.my.movierecord.movie.service.ContentService;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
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

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 운영과 같은 MySQL(InnoDB, REPEATABLE READ)에서 콘텐츠 첫 저장 경쟁에 진 쪽이 먼저 저장된 행을 쓰는지 본다.
 * 진 쪽 트랜잭션은 이미 스냅샷을 갖고 있어 일반 조회로는 나중에 커밋된 행을 보지 못한다. H2 는 이 동작이 달라 여기서만 확인할 수 있다.
 *
 * <p>Docker 가 없으면 건너뛴다(로컬). CI 에서는 {@code DockerAvailableInCiTest}가 Docker 가 있는지 확인한다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Testcontainers(disabledWithoutDocker = true)
class ContentServiceFirstSaveMySqlTest {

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
    ContentService contentService;
    @Autowired
    ContentRepository contentRepository;
    @Autowired
    PlatformTransactionManager transactionManager;

    @AfterEach
    void tearDown() {
        contentRepository.deleteAll();
    }

    @Test
    @DisplayName("스냅샷 뒤에 다른 트랜잭션이 같은 콘텐츠를 커밋해도 findOrCreate 는 실패하지 않고 그 행을 돌려준다")
    void findOrCreate_usesRowCommittedAfterSnapshot() {
        ContentId id = ContentId.of(9101L, "movie");
        TransactionTemplate current = new TransactionTemplate(transactionManager);
        current.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        TransactionTemplate other = new TransactionTemplate(transactionManager);
        other.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        Content[] result = new Content[1];
        boolean[] seenBySelect = new boolean[1];
        current.executeWithoutResult(status -> {
            // 스냅샷을 만든다(기록 저장이 콘텐츠를 처음 조회하는 것과 같다).
            assertThat(contentRepository.findById(id)).isEmpty();

            // 다른 트랜잭션(다른 스레드)이 같은 콘텐츠를 먼저 저장하고 커밋한다.
            CompletableFuture.runAsync(() -> other.executeWithoutResult(s -> {
                Content theirs = Content.of(9101L, "movie");
                theirs.updatePosterPath("/theirs.jpg");
                contentRepository.saveAndFlush(theirs);
            })).join();

            seenBySelect[0] = contentRepository.findById(id).isPresent();
            result[0] = contentService.findOrCreate(9101L, "movie", "/mine.jpg");
            assertThat(status.isRollbackOnly()).isFalse();
        });

        assertThat(seenBySelect[0]).as("대조군: 일반 조회는 스냅샷이라 나중에 커밋된 행을 보지 못한다").isFalse();
        assertThat(result[0].getId()).isEqualTo(id);
        assertThat(result[0].getPosterPath()).isEqualTo("/theirs.jpg");
        assertThat(contentRepository.count()).isEqualTo(1);
    }
}
