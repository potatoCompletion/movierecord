package com.my.movierecord.auth.service;

import com.my.movierecord.auth.repository.RefreshTokenRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.function.Function;
import java.util.function.ToIntFunction;

/**
 * 만료 시각이 지난 지 보관 기간({@link RefreshTokenCleanupProperties#retention()})이 넘은 리프레시 토큰 행을 지운다.
 *
 * <p>폐기 여부는 보지 않는다. 폐기됐지만 아직 만료되지 않은 행은 남긴다. 재사용 탐지({@link TokenService#refresh})는 폐기된 행이
 * 남아 있어야 동작하기 때문이다(행이 없으면 "모르는 토큰"으로 401 만 내고 family 를 폐기하지 않는다). 만료된 토큰은 그 행이 있어도
 * 거부되고, 리프레시 쿠키의 Max-Age 가 토큰 TTL 과 같아 정상 브라우저는 만료 뒤 그 토큰을 보내지 않는다.
 *
 * <p>한 번에 {@code batchSize} 행씩 기본 키로 지우고, 묶음마다 트랜잭션을 끝낸다. 고르는 조회는 잠그지 않고, 지우는 쪽은 지울 행만
 * 잠그므로 같은 시각의 재발급·로그아웃(살아 있는 행의 UPDATE)을 기다리게 하지 않는다.
 */
@Service
@RequiredArgsConstructor
public class RefreshTokenCleanupService {

    private final RefreshTokenRepository refreshTokenRepository;
    private final RefreshTokenCleanupProperties properties;

    /**
     * {@code now - retention} 보다 이르게 만료된 행을 모두 지우고 지운 행 수를 돌려준다. 경계 시각에 만료된 행은 남긴다.
     *
     * @param now 기준 시각. 토큰의 {@code expires_at} 과 같은 기준(서비스 {@code Clock}, Asia/Seoul 로컬 시각)이어야 한다.
     */
    public int purgeExpired(LocalDateTime now) {
        LocalDateTime cutoff = now.minus(properties.retention());
        return purgeInBatches(page -> refreshTokenRepository.findIdsExpiredBefore(cutoff, page),
                ids -> refreshTokenRepository.deleteExpiredByIds(ids, cutoff));
    }

    /**
     * 사용자 행이 없는 토큰(고아)을 모두 지우고 지운 행 수를 돌려준다. 만료 여부와 관계없다. 회원 탈퇴와 동시에 진행되던 재발급이 탈퇴 뒤에
     * 새 토큰(접속 IP·User-Agent 포함)을 남긴 경우를 마저 파기한다. 재사용 탐지는 사용자가 없으면 의미가 없으므로 남길 이유가 없다.
     */
    public int purgeOrphaned() {
        return purgeInBatches(refreshTokenRepository::findOrphanIds, refreshTokenRepository::deleteOrphansByIds);
    }

    private int purgeInBatches(Function<Pageable, List<Long>> select, ToIntFunction<List<Long>> delete) {
        PageRequest firstBatch = PageRequest.of(0, properties.batchSize());
        int total = 0;
        while (true) {
            List<Long> ids = select.apply(firstBatch);
            if (ids.isEmpty()) {
                return total;
            }
            int deleted = delete.applyAsInt(ids);
            total += deleted;
            // 덜 찼으면 남은 대상이 없다. 하나도 못 지웠으면 같은 id 를 다시 고르게 되므로 멈춘다.
            if (ids.size() < properties.batchSize() || deleted == 0) {
                return total;
            }
        }
    }
}
