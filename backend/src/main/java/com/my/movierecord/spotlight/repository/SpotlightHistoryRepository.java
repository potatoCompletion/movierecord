package com.my.movierecord.spotlight.repository;

import com.my.movierecord.spotlight.domain.SpotlightHistory;
import java.time.LocalDate;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SpotlightHistoryRepository extends JpaRepository<SpotlightHistory, Long> {

    /** 그 날짜의 이력. 예전에 같은 날짜가 두 번 저장됐어도 먼저 저장된 것 하나를 쓴다. */
    Optional<SpotlightHistory> findFirstBySelectedAtOrderByIdAsc(LocalDate selectedAt);

    /** 그 날짜보다 앞선 가장 최근 이력(폴백용). 미리 저장된 다음 날 이력은 고르지 않는다. */
    Optional<SpotlightHistory> findFirstBySelectedAtBeforeOrderBySelectedAtDescIdDesc(LocalDate selectedAt);
}
