package com.my.movierecord.movie.repository;

import com.my.movierecord.movie.domain.Content;
import com.my.movierecord.movie.domain.ContentId;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ContentRepository extends JpaRepository<Content, ContentId> {

    /**
     * 행이 없을 때만 넣는다. 같은 키가 이미 있으면(다른 요청이 먼저 넣었으면) 아무것도 바꾸지 않고 오류도 내지 않는다.
     * 예외가 나지 않으므로 호출한 트랜잭션이 롤백 전용으로 바뀌지 않는다.
     *
     * @return 새로 넣었으면 1, 이미 있었으면 0
     */
    @Modifying
    @Query(value = """
            INSERT INTO content (tmdb_id, media_type, poster_path)
            VALUES (:tmdbId, :mediaType, :posterPath)
            ON DUPLICATE KEY UPDATE tmdb_id = tmdb_id
            """, nativeQuery = true)
    int insertIfAbsent(@Param("tmdbId") Long tmdbId,
                       @Param("mediaType") String mediaType,
                       @Param("posterPath") String posterPath);

    /**
     * 잠금 읽기(공유 잠금). 일반 조회와 달리 트랜잭션 스냅샷이 아니라 최신 커밋 기준으로 읽으므로,
     * REPEATABLE READ 트랜잭션 안에서도 스냅샷 이후 다른 트랜잭션이 넣은 행을 본다.
     */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("SELECT c FROM Content c WHERE c.id = :id")
    Optional<Content> findLatestById(@Param("id") ContentId id);
}
