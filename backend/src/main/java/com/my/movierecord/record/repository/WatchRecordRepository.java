package com.my.movierecord.record.repository;

import com.my.movierecord.record.domain.WatchRecord;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface WatchRecordRepository extends JpaRepository<WatchRecord, Long> {

    @Query("SELECT wr FROM WatchRecord wr LEFT JOIN FETCH wr.content LEFT JOIN FETCH wr.user LEFT JOIN FETCH wr.emotions WHERE wr.id = :id")
    Optional<WatchRecord> findByIdWithFetch(@Param("id") Long id);

    @EntityGraph(attributePaths = {"user", "content"})
    @Override
    Page<WatchRecord> findAll(Pageable pageable);

    @EntityGraph(attributePaths = {"user", "content"})
    Page<WatchRecord> findByUserId(Long userId, Pageable pageable);

    @Query("SELECT wr FROM WatchRecord wr LEFT JOIN FETCH wr.user WHERE wr.content.id.tmdbId = :tmdbId AND wr.content.id.mediaType = :mediaType ORDER BY wr.createdAt DESC")
    List<WatchRecord> findByContent(@Param("tmdbId") Long tmdbId, @Param("mediaType") String mediaType);

    @Query("""
            SELECT wr.content.id.tmdbId       AS tmdbId,
                   wr.content.id.mediaType    AS mediaType,
                   wr.title                   AS title,
                   wr.content.posterPath      AS posterPath,
                   AVG(wr.rating)             AS avgRating,
                   COUNT(wr)                  AS reviewCount
            FROM WatchRecord wr
            WHERE wr.rating IS NOT NULL
                       AND wr.createdAt >= :startDateTime
            GROUP BY wr.content.id.tmdbId,
                     wr.content.id.mediaType,
                     wr.title,
                     wr.content.posterPath
            ORDER BY AVG(wr.rating) DESC, COUNT(wr) DESC
            """)
    List<TopRatingProjection> findTopRated(@Param("startDateTime")LocalDateTime startDateTime, Pageable pageable);

    @EntityGraph(attributePaths = {"user", "content"})
    List<WatchRecord> findTop4ByOrderByCreatedAtDesc();

    /**
     * 회원 탈퇴: 그 회원의 기록에 달린 감정 태그를 지운다. FK({@code fk_watch_record_emotion})의 ON DELETE CASCADE 에 기대지 않고
     * 기록보다 먼저 직접 지운다. 호출하는 쪽의 트랜잭션 안에서만 부른다.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "DELETE FROM watch_record_emotion"
            + " WHERE watch_record_id IN (SELECT id FROM watch_record WHERE user_id = :userId)", nativeQuery = true)
    int deleteEmotionsOfUser(@Param("userId") Long userId);

    /** 회원 탈퇴: 그 회원의 기록을 모두 지운다. 감정 태그는 {@link #deleteEmotionsOfUser}로 먼저 지운다. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM WatchRecord wr WHERE wr.user.id = :userId")
    int deleteAllOfUser(@Param("userId") Long userId);
}
