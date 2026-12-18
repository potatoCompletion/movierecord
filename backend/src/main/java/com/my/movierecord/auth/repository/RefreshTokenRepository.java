package com.my.movierecord.auth.repository;

import com.my.movierecord.auth.domain.RefreshToken;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, Long> {

    Optional<RefreshToken> findByTokenHash(String tokenHash);

    /**
     * 원자적 one-time-use 소비: 아직 미폐기(revoked_at IS NULL)인 경우에만 폐기하고 갱신된 행 수를 반환한다.
     * 동시 재발급 요청을 DB 행 잠금으로 직렬화해 정확히 하나만 1을 받게 하여 TOCTOU 레이스를 차단한다.
     */
    @Modifying
    @Query("update RefreshToken r set r.revokedAt = :now where r.tokenHash = :hash and r.revokedAt is null")
    int revokeIfActive(@Param("hash") String hash, @Param("now") LocalDateTime now);

    /**
     * 한 로그인(family)의 아직 폐기되지 않은 토큰을 조건부 UPDATE 한 번으로 모두 폐기하고 갱신된 행 수를 반환한다.
     * 조회 후 엔티티별로 폐기하면 트랜잭션의 읽기 스냅샷에 없는 행(다른 트랜잭션이 그 뒤에 커밋한 토큰)을 놓칠 수 있다.
     * UPDATE 는 최신 커밋 기준으로 행을 고른다(InnoDB current read). 영속성 컨텍스트는 앞뒤로 flush·clear 한다.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update RefreshToken r set r.revokedAt = :now where r.familyId = :familyId and r.revokedAt is null")
    int revokeFamilyIfActive(@Param("familyId") String familyId, @Param("now") LocalDateTime now);

    /** {@link #revokeFamilyIfActive}와 같고, 그 사용자의 토큰만 폐기한다(로그아웃 대체 경로). */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update RefreshToken r set r.revokedAt = :now"
            + " where r.familyId = :familyId and r.userId = :userId and r.revokedAt is null")
    int revokeFamilyOfUserIfActive(@Param("familyId") String familyId, @Param("userId") Long userId,
                                   @Param("now") LocalDateTime now);

    /** 한 사용자의 아직 폐기되지 않은 토큰을 조건부 UPDATE 한 번으로 모두 폐기한다(회원 탈퇴 등). */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update RefreshToken r set r.revokedAt = :now where r.userId = :userId and r.revokedAt is null")
    int revokeAllOfUserIfActive(@Param("userId") Long userId, @Param("now") LocalDateTime now);

    /**
     * 사용자 행이 없는 토큰(고아)의 id 를 id 순으로 {@code page} 크기만큼 고른다. 잠금 없는 일반 조회다. 회원 탈퇴는 그 회원의 토큰을
     * 같은 트랜잭션에서 지우지만, 동시에 진행되던 재발급이 탈퇴 뒤에 새 토큰을 남길 수 있어 정리 작업이 이것으로 마저 지운다.
     */
    @Query("select r.id from RefreshToken r where not exists (select u.id from User u where u.id = r.userId) order by r.id")
    List<Long> findOrphanIds(Pageable page);

    /** 고른 고아 토큰 행을 지운다. 그사이 같은 id 의 사용자가 생길 수는 없지만 조건을 다시 본다. 한 번이 한 트랜잭션이다. */
    @Transactional
    @Modifying
    @Query("delete from RefreshToken r where r.id in :ids and not exists (select u.id from User u where u.id = r.userId)")
    int deleteOrphansByIds(@Param("ids") Collection<Long> ids);

    /** 회원 탈퇴: 그 회원의 리프레시 토큰 행(폐기된 것, 접속 IP·User-Agent 포함)을 모두 지운다. 호출하는 쪽의 트랜잭션 안에서만 부른다. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from RefreshToken r where r.userId = :userId")
    int deleteAllOfUser(@Param("userId") Long userId);

    /**
     * 정리 대상(만료 시각이 {@code cutoff} 보다 이른 행)의 id 를 id 순으로 {@code page} 크기만큼 고른다. 잠금 없는 일반 조회다.
     * {@code expires_at} 에는 인덱스가 없어 테이블을 훑지만, 정리 작업이 행 수를 최근 (토큰 TTL + 보관 기간) 동안 발급된 행으로 묶어 둔다.
     */
    @Query("select r.id from RefreshToken r where r.expiresAt < :cutoff order by r.id")
    List<Long> findIdsExpiredBefore(@Param("cutoff") LocalDateTime cutoff, Pageable page);

    /**
     * 고른 id 의 행을 지운다. 기본 키로 지워 그 행만 잠그고, 재발급이 갱신하는 살아 있는 토큰 행은 잠그지 않는다.
     * 조회와 삭제 사이에 조건이 바뀌지 않았는지 {@code expires_at} 을 다시 본다(이 값은 발급 뒤 바뀌지 않는다). 한 번이 한 트랜잭션이다.
     */
    @Transactional
    @Modifying
    @Query("delete from RefreshToken r where r.id in :ids and r.expiresAt < :cutoff")
    int deleteExpiredByIds(@Param("ids") Collection<Long> ids, @Param("cutoff") LocalDateTime cutoff);
}
