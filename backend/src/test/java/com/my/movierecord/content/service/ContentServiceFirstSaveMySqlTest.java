package com.my.movierecord.content.service;

import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.enums.UserStatus;
import com.my.movierecord.auth.repository.UserRepository;
import com.my.movierecord.movie.domain.Content;
import com.my.movierecord.movie.domain.ContentId;
import com.my.movierecord.movie.repository.ContentRepository;
import com.my.movierecord.movie.service.ContentService;
import com.my.movierecord.record.domain.WatchRecord;
import com.my.movierecord.record.enums.Emotion;
import com.my.movierecord.record.enums.Immersion;
import com.my.movierecord.record.enums.Story;
import com.my.movierecord.record.enums.Taste;
import com.my.movierecord.record.repository.WatchRecordRepository;
import com.my.movierecord.record.service.WatchRecordSaveCommand;
import com.my.movierecord.record.service.WatchRecordService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
    @Autowired
    WatchRecordService watchRecordService;
    @Autowired
    WatchRecordRepository watchRecordRepository;
    @Autowired
    UserRepository userRepository;

    private final List<Long> userIds = new ArrayList<>();

    @AfterEach
    void tearDown() {
        watchRecordRepository.deleteAll(watchRecordRepository.findAll().stream()
                .filter(record -> userIds.contains(record.getUser().getId()))
                .toList());
        contentRepository.deleteAll();
        userRepository.deleteAllById(userIds);
        userIds.clear();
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

    @Test
    @DisplayName("경쟁 트랜잭션이 같은 콘텐츠를 넣고 커밋하지 않은 동안 findOrCreate 는 기다렸다가, 커밋되면 예외 없이 그 행을 돌려준다")
    void findOrCreate_waitsForUncommittedCompetitor() throws Exception {
        ContentId id = ContentId.of(9102L, "tv");
        CountDownLatch inserted = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> competitor = pool.submit(() -> new TransactionTemplate(transactionManager).executeWithoutResult(s -> {
                Content theirs = Content.of(9102L, "tv");
                theirs.updatePosterPath("/theirs.jpg");
                contentRepository.saveAndFlush(theirs);
                inserted.countDown();
                awaitQuietly(release); // 커밋하지 않은 채 대기
            }));
            assertThat(inserted.await(30, TimeUnit.SECONDS)).as("경쟁자가 행을 넣었다").isTrue();

            Future<Content> mine = pool.submit(() -> new TransactionTemplate(transactionManager)
                    .execute(s -> contentService.findOrCreate(9102L, "tv", "/mine.jpg")));
            // 경쟁자가 커밋하기 전에는 같은 키의 삽입이 잠금을 기다리므로 끝나지 않는다.
            assertThatThrownBy(() -> mine.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);

            release.countDown();
            competitor.get(30, TimeUnit.SECONDS);
            Content result = mine.get(30, TimeUnit.SECONDS);

            assertThat(result.getId()).isEqualTo(id);
            assertThat(result.getPosterPath()).as("먼저 저장된(경쟁자의) 행").isEqualTo("/theirs.jpg");
            assertThat(contentRepository.count()).isEqualTo(1);
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("같은 새 작품으로 기록 두 건을 동시에 저장해도 둘 다 성공하고 content 행은 하나다")
    void concurrentCreate_sameNewContent_bothSucceed() throws Exception {
        Long userId = createUser().getId();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (long tmdbId = 9201L; tmdbId <= 9205L; tmdbId++) {
                CountDownLatch ready = new CountDownLatch(2);
                CountDownLatch go = new CountDownLatch(1);
                List<Future<WatchRecord>> futures = new ArrayList<>();
                for (int i = 0; i < 2; i++) {
                    WatchRecordSaveCommand command = command(tmdbId, userId);
                    futures.add(pool.submit(() -> {
                        ready.countDown();
                        assertThat(go.await(30, TimeUnit.SECONDS)).isTrue();
                        return watchRecordService.create(command);
                    }));
                }
                assertThat(ready.await(30, TimeUnit.SECONDS)).isTrue();
                go.countDown();
                for (Future<WatchRecord> future : futures) {
                    assertThat(future.get(30, TimeUnit.SECONDS).getId()).isNotNull();
                }

                ContentId key = ContentId.of(tmdbId, "movie");
                long rows = contentRepository.findAll().stream()
                        .filter(content -> content.getId().equals(key))
                        .count();
                assertThat(rows).as("tmdbId=%d 의 content 행", tmdbId).isEqualTo(1);
                assertThat(watchRecordRepository.findByContent(tmdbId, "movie")).hasSize(2);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    private User createUser() {
        String username = "mysql-content-" + UUID.randomUUID().toString().substring(0, 8);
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

    private static WatchRecordSaveCommand command(long tmdbId, Long userId) {
        return new WatchRecordSaveCommand("동시 저장", LocalDate.of(2024, 6, 1), tmdbId, "movie", "/p.jpg", null,
                Immersion.GOOD, Story.CONVINCING, Set.of(Emotion.FUNNY), null, null, Taste.MATCH,
                new BigDecimal("4.0"), userId);
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            latch.await(30, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
