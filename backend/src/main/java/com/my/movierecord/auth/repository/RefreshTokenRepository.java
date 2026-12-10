package com.my.movierecord.auth.repository;

import com.my.movierecord.auth.domain.RefreshToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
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
}
