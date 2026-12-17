package com.my.movierecord.admin.service;

import com.my.movierecord.admin.exception.InvalidStatusTransitionException;
import com.my.movierecord.api.generated.model.AdminUser;
import com.my.movierecord.api.generated.model.AdminUserStatus;
import com.my.movierecord.auth.domain.RefreshToken;
import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.enums.UserStatus;
import com.my.movierecord.auth.repository.RefreshTokenRepository;
import com.my.movierecord.auth.repository.UserRepository;
import com.my.movierecord.auth.service.TokenService;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 회원 상태 변경이 다른 요청과 겹쳐도 잘못된 전이가 되지 않는지 본다. H2(MODE=MySQL)와 MySQL(Testcontainers) 하위 클래스가 같은
 * 검사를 돌린다. 스냅샷 읽기와 UPDATE 의 동작이 DB 와 격리 수준에 따라 다르기 때문이다.
 *
 * <p>여러 트랜잭션이 실제로 커밋돼야 하므로 테스트 트랜잭션을 두지 않고, 만든 행은 여기서 직접 지운다.
 */
abstract class AdminUserStatusRaceTestBase {

    private static final String ADMIN = "race_admin";

    @Autowired
    AdminUserApiService adminUserApiService;

    @Autowired
    UserRepository userRepository;

    @Autowired
    RefreshTokenRepository refreshTokenRepository;

    @Autowired
    TokenService tokenService;

    @Autowired
    PlatformTransactionManager transactionManager;

    private final List<Long> userIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        saveUser(ADMIN, UserStatus.ACTIVE, "ROLE_ADMIN");
    }

    @AfterEach
    void tearDown() {
        refreshTokenRepository.deleteAll(
                refreshTokenRepository.findAll().stream().filter(t -> userIds.contains(t.getUserId())).toList());
        userRepository.deleteAllById(userIds);
        userIds.clear();
    }

    /** 승인이 회원을 PENDING 으로 읽은 뒤 다른 관리자의 탈퇴가 먼저 커밋된 상황. 읽은 값으로 판단하면 탈퇴한 회원이 활성이 된다. */
    @Test
    void 읽은_뒤_탈퇴된_회원은_승인되지_않는다() {
        User target = saveUser("race_target", UserStatus.PENDING, "ROLE_USER");

        assertThatThrownBy(() -> inTransaction(() -> {
            assertThat(userRepository.findById(target.getId()).orElseThrow().getStatus()).isEqualTo(UserStatus.PENDING);
            inOtherThread(() -> adminUserApiService.withdraw(target.getId(), ADMIN));
            adminUserApiService.approve(target.getId(), ADMIN);
        })).isInstanceOf(InvalidStatusTransitionException.class);

        assertThat(storedStatus(target)).isEqualTo(UserStatus.WITHDRAWN);
    }

    /**
     * 로그인 처리가 회원을 활성으로 읽은 뒤 탈퇴가 커밋된 상황. 로그인 시각을 저장하면서 읽어 둔 상태까지 다시 쓰면 탈퇴가
     * 취소된다.
     */
    @Test
    void 로그인_시각_저장이_그사이_커밋된_탈퇴를_되돌리지_않는다() {
        User target = saveUser("race_target", UserStatus.ACTIVE, "ROLE_USER");
        LocalDateTime loginAt = LocalDateTime.of(2026, 12, 17, 10, 0);

        inTransaction(() -> {
            User loggingIn = userRepository.findById(target.getId()).orElseThrow();
            inOtherThread(() -> adminUserApiService.withdraw(target.getId(), ADMIN));
            loggingIn.recordLogin(loginAt);
        });

        assertThat(storedStatus(target)).isEqualTo(UserStatus.WITHDRAWN);
        assertThat(userRepository.findById(target.getId()).orElseThrow().getLastLoginAt()).isEqualTo(loginAt);
    }

    @Test
    void 닉네임_저장이_그사이_커밋된_탈퇴를_되돌리지_않는다() {
        User target = saveUser("race_target", UserStatus.ACTIVE, "ROLE_USER");

        inTransaction(() -> {
            User renaming = userRepository.findById(target.getId()).orElseThrow();
            inOtherThread(() -> adminUserApiService.withdraw(target.getId(), ADMIN));
            renaming.updateNickname("race_renamed");
        });

        assertThat(storedStatus(target)).isEqualTo(UserStatus.WITHDRAWN);
    }

    /** 승인 → 탈퇴 순서로 처리되면 둘 다 성공하는 것이 맞다. 어느 순서든 탈퇴가 성공했으면 마지막 상태는 탈퇴여야 한다. */
    @RepeatedTest(5)
    void 승인과_탈퇴가_동시에_와도_탈퇴한_회원이_활성으로_남지_않는다() throws Exception {
        User target = saveUser("race_target", UserStatus.PENDING, "ROLE_USER");

        List<Optional<AdminUser>> results = runTogether(
                () -> adminUserApiService.approve(target.getId(), ADMIN),
                () -> adminUserApiService.withdraw(target.getId(), ADMIN));

        results.get(0).ifPresent(approved -> assertThat(approved.getStatus()).isEqualTo(AdminUserStatus.ACTIVE));
        assertThat(results.get(1)).as("탈퇴는 승인 앞뒤 어느 쪽이든 허용되는 전이다").isPresent();
        assertThat(storedStatus(target)).isEqualTo(UserStatus.WITHDRAWN);
    }

    @RepeatedTest(5)
    void 같은_탈퇴가_동시에_오면_하나만_성공하고_토큰은_모두_폐기된다() throws Exception {
        User target = saveUser("race_target", UserStatus.ACTIVE, "ROLE_USER");
        tokenService.issueTokenPair(target);
        tokenService.issueTokenPair(target);

        List<Optional<AdminUser>> results = runTogether(
                () -> adminUserApiService.withdraw(target.getId(), ADMIN),
                () -> adminUserApiService.withdraw(target.getId(), ADMIN));

        assertThat(results.stream().filter(Optional::isPresent)).hasSize(1);
        assertThat(storedStatus(target)).isEqualTo(UserStatus.WITHDRAWN);
        assertThat(refreshTokenRepository.findAll().stream().filter(t -> t.getUserId().equals(target.getId())))
                .hasSize(2).allMatch(RefreshToken::isRevoked);
    }

    /** 두 처리를 함께 출발시킨다. 허용되지 않는 전이로 거절된 쪽은 빈 값이고, 그 밖의 예외는 테스트 실패다. */
    private static List<Optional<AdminUser>> runTogether(Callable<AdminUser> first, Callable<AdminUser> second)
            throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            List<Future<AdminUser>> futures = new ArrayList<>();
            for (Callable<AdminUser> action : List.of(first, second)) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return action.call();
                }));
            }
            ready.await();
            go.countDown();

            List<Optional<AdminUser>> results = new ArrayList<>();
            for (Future<AdminUser> future : futures) {
                results.add(resultOf(future));
            }
            return results;
        }
    }

    private static Optional<AdminUser> resultOf(Future<AdminUser> future) throws Exception {
        try {
            return Optional.of(future.get());
        } catch (ExecutionException e) {
            assertThat(e.getCause()).isInstanceOf(InvalidStatusTransitionException.class);
            return Optional.empty();
        }
    }

    private void inTransaction(Runnable work) {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> work.run());
    }

    private static void inOtherThread(Runnable work) {
        CompletableFuture.runAsync(work).join();
    }

    private UserStatus storedStatus(User user) {
        return userRepository.findById(user.getId()).orElseThrow().getStatus();
    }

    private User saveUser(String username, UserStatus status, String role) {
        User user = userRepository.save(User.builder()
                .username(username)
                .password("{noop}x")
                .name("이름")
                .nickname(username)
                .status(status)
                .role(role)
                .build());
        userIds.add(user.getId());
        return user;
    }
}
