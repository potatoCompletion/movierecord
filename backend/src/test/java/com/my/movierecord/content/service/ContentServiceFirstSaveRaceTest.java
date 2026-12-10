package com.my.movierecord.content.service;

import com.my.movierecord.config.JpaAuditingConfig;
import com.my.movierecord.movie.domain.Content;
import com.my.movierecord.movie.domain.ContentId;
import com.my.movierecord.movie.repository.ContentRepository;
import com.my.movierecord.movie.service.ContentService;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.BDDMockito.willReturn;

/**
 * 같은 콘텐츠를 두 요청이 동시에 처음 저장하는 경쟁. 진 쪽도 실패하지 않고 먼저 저장된 행을 써야 하며,
 * 호출한 트랜잭션(기록 저장)은 그대로 커밋돼야 한다. 실제 스키마(Flyway)로 확인한다.
 *
 * <p>커밋 여부와 다른 스레드의 트랜잭션을 봐야 하므로 테스트 트랜잭션을 쓰지 않고, 만든 행은 직접 지운다.
 * REPEATABLE READ 스냅샷 문제는 H2 로 재현되지 않아 {@code ContentServiceFirstSaveMySqlTest} 에서 본다.
 */
@DataJpaTest
@ActiveProfiles("test")
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({ContentService.class, JpaAuditingConfig.class})
class ContentServiceFirstSaveRaceTest {

    @Autowired
    ContentService contentService;

    @MockitoSpyBean
    ContentRepository contentRepository;

    @Autowired
    PlatformTransactionManager transactionManager;

    @AfterEach
    void tearDown() {
        contentRepository.deleteAll();
    }

    @Test
    void 처음_조회_뒤_다른_요청이_먼저_저장했으면_그_행을_쓰고_트랜잭션은_커밋된다() {
        ContentId id = ContentId.of(9001L, "movie");
        Content theirs = Content.of(9001L, "movie");
        theirs.updatePosterPath("/theirs.jpg");
        contentRepository.saveAndFlush(theirs);
        // 처음 조회는 "없음"을 봤는데 그 사이 다른 요청이 같은 콘텐츠를 저장한 상황.
        willReturn(Optional.empty()).given(contentRepository).findById(id);

        TransactionTemplate caller = new TransactionTemplate(transactionManager);
        Content result = caller.execute(status -> {
            Content found = contentService.findOrCreate(9001L, "movie", "/mine.jpg");
            assertThat(status.isRollbackOnly()).as("호출한 트랜잭션이 롤백 전용이 되면 안 된다").isFalse();
            return found;
        });

        assertThat(result.getId()).isEqualTo(id);
        assertThat(result.getPosterPath()).as("먼저 저장된 행을 그대로 쓴다").isEqualTo("/theirs.jpg");
        assertThat(contentRepository.count()).isEqualTo(1);
    }

    @Test
    void 두_요청이_동시에_처음_저장해도_둘_다_성공하고_행은_하나다() throws Exception {
        ContentId id = ContentId.of(9002L, "tv");
        // 두 요청이 모두 "없음"을 본 뒤에 넣도록, 처음 조회 지점에서 서로 기다리게 한다.
        // 이 시점에는 실제로 행이 없으므로 "없음"을 그대로 돌려준다(리포지터리 프록시의 실제 메서드는 스파이에서 부를 수 없다).
        CyclicBarrier bothChecked = new CyclicBarrier(2);
        willAnswer(invocation -> {
            bothChecked.await(5, TimeUnit.SECONDS);
            return Optional.empty();
        }).given(contentRepository).findById(eq(id));

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Content>> futures = new ArrayList<>();
            for (String poster : List.of("/first.jpg", "/second.jpg")) {
                futures.add(pool.submit(() -> new TransactionTemplate(transactionManager)
                        .execute(status -> contentService.findOrCreate(9002L, "tv", poster))));
            }
            for (Future<Content> future : futures) {
                assertThat(future.get(10, TimeUnit.SECONDS).getId()).isEqualTo(id);
            }
        } finally {
            pool.shutdownNow();
        }

        // findById 는 위에서 기다리도록 바꿔 두었으므로 findAll 로 확인한다.
        assertThat(contentRepository.findAll()).singleElement()
                .satisfies(content -> assertThat(content.getId()).isEqualTo(id));
    }
}
