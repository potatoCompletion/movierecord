package com.my.movierecord.auth.repository;

import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.enums.UserStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByUsername(String username);
    Optional<User> findByProviderAndProviderId(String provider, String providerId);
    boolean existsByUsername(String username);
    boolean existsByNickname(String nickname);
    boolean existsByNicknameAndIdNot(String nickname, Long id);
    List<User> findAllByStatusNotOrderByCreatedAtDesc(UserStatus status);

    /**
     * 관리자 API 의 회원 목록. 관리자, 승인 대기, 활성, 이용 정지 순이고 같은 묶음은 최근 가입 순이다. 가입 시각이 같아도 순서가
     * 바뀌지 않게 마지막에 id 로 정한다.
     */
    @Query("""
           SELECT u FROM User u WHERE u.status IN :statuses
           ORDER BY CASE WHEN u.status = 'SUSPENDED' THEN 3
                         WHEN u.role = 'ROLE_ADMIN' THEN 0
                         WHEN u.status = 'PENDING' THEN 1 ELSE 2 END,
           u.createdAt DESC, u.id DESC
           """)
    List<User> findAllForAdminByStatusIn(@Param("statuses") Collection<UserStatus> statuses);

    /**
     * 지금 상태가 {@code from} 중 하나일 때만 {@code to} 로 바꾸고 바뀐 행 수(0 또는 1)를 돌려준다. 상태 확인과 변경이 UPDATE 한
     * 번이라 그 사이에 다른 요청이 끼어들지 못한다. UPDATE 는 트랜잭션의 읽기 스냅샷이 아니라 최신 커밋 기준으로 행을 고른다
     * (InnoDB current read). 영속성 컨텍스트는 앞뒤로 flush·clear 한다.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update User u set u.status = :to where u.id = :id and u.status in :from")
    int changeStatusIfIn(@Param("id") Long id, @Param("from") Collection<UserStatus> from, @Param("to") UserStatus to);

    List<User> findAllByOrderByCreatedAtDesc();

    /**
     * 회원 탈퇴용 조회. 행을 쓰기 잠금(SELECT ... FOR UPDATE)으로 읽는다. 탈퇴 트랜잭션이 끝날 때까지 같은 회원의 기록 저장
     * (watch_record 의 FK 가 부모 행을 공유 잠금)과 관리자 상태 변경이 기다린다. 그래서 기록을 지운 뒤 새 기록이 끼어들어 계정 삭제가
     * FK 위반으로 실패하는 일이 없다.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.username = :username")
    Optional<User> findByUsernameForUpdate(@Param("username") String username);

    /** 회원 탈퇴: 계정 행을 지운다. 기록·토큰을 먼저 지운 같은 트랜잭션 안에서만 부른다. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from User u where u.id = :id")
    int deleteUserById(@Param("id") Long id);
}
