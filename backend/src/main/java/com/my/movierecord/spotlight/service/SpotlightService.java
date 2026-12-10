package com.my.movierecord.spotlight.service;

import com.my.movierecord.omdb.client.OmdbClient;
import com.my.movierecord.omdb.dto.OmdbRating;
import com.my.movierecord.spotlight.domain.SpotlightHistory;
import com.my.movierecord.spotlight.dto.SpotlightDto;
import com.my.movierecord.spotlight.repository.SpotlightHistoryRepository;
import com.my.movierecord.tmdb.client.TmdbClient;
import com.my.movierecord.tmdb.dto.TmdbDiscoverItem;
import com.my.movierecord.tmdb.dto.TmdbMovieDetail;
import com.my.movierecord.tmdb.image.PosterSize;
import com.my.movierecord.tmdb.image.TmdbImageUrlProvider;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.locks.ReentrantLock;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@Slf4j
public class SpotlightService {

    private static final int SLIDE_COUNT    = 3;
    /** 품질 조건을 만족하는 영화를 찾기 위해 페이지를 재시도하는 최대 횟수 */
    private static final int MAX_PAGE_TRIES = 10;
    /** TMDB API 최대 허용 페이지 수 */
    private static final int TMDB_MAX_PAGES = 500;

    private final TmdbClient tmdbClient;
    private final OmdbClient omdbClient;
    private final SpotlightHistoryRepository spotlightHistoryRepository;
    private final TmdbImageUrlProvider images;
    private final CircuitBreakerRegistry circuitBreakerRegistry;

    /**
     * 같은 날짜 이력이 두 번 저장되지 않게 "있는지 다시 보고 저장"을 직렬화한다. 앱 컨테이너가 하나라 JVM 락으로 충분하다.
     * 저장은 repository 의 자체 트랜잭션으로 락 안에서 커밋되므로 다음 스레드는 커밋된 행을 본다.
     */
    private final ReentrantLock saveLock = new ReentrantLock();

    /**
     * 덜 채워진 결과를 캐시하지 않는 조건. {@link #getSpotlights} 와 {@link #warmSpotlights} 가 같은 캐시·키·조건을 쓴다.
     */
    private static final String SKIP_PARTIAL_WHILE_CIRCUIT_NOT_CLOSED =
            "#result == null or (#result.size() < " + SLIDE_COUNT + " and !#root.target.isOmdbCircuitClosed())";

    /** 품질 검증을 통과한 영화 데이터 (imdbId, RT 점수 포함) */
    private record MovieWithRatings(TmdbDiscoverItem item, String imdbId, String rtScore) {}

    /**
     * 홈 요청용 {@code date} 날짜의 스포트라이트. 그 날짜 이력이 있으면 그것을 첫 슬라이드로 쓰고, 없으면 새로 골라 저장한다.
     *
     * <p>OMDb 서킷이 닫혀 있지 않으면(OPEN, FORCED_OPEN, HALF_OPEN) 외부 API 를 부르지 않고 바로 폴백한다.
     * 후보마다 OMDb 를 부르므로 HALF_OPEN 시험 호출을 홈 요청이 다 써 버리지 않게 하려는 것으로,
     * HALF_OPEN 시험 호출은 상세 화면 트래픽과 23시 워밍({@link #warmSpotlights})이 맡는다.
     *
     * <p>이때 나온 덜 채워진 결과(3편 미만, 그 날짜 이력만 또는 이전 날짜 폴백)는 캐시하지 않는다.
     * 하루짜리 캐시라 저장하면 OMDb 가 복구돼도 그날 내내 덜 채워진 스포트라이트가 나간다. 대신 서킷이 닫힐 때까지
     * 홈 요청마다 이 메서드가 다시 돌지만, 외부 호출 없이 DB 조회 두 번 정도로 끝난다.
     * 서킷이 닫혀 있는데 품질 조건을 못 채운 결과는 예전처럼 캐시해 요청마다 탐색이 반복되지 않게 한다.
     *
     * <p>외부 호출 동안 DB 커넥션을 잡지 않도록 메서드 전체 트랜잭션은 두지 않는다.
     */
    @Cacheable(value = "todaySpotlight", key = "#date.toString()", unless = SKIP_PARTIAL_WHILE_CIRCUIT_NOT_CLOSED)
    public List<SpotlightDto> getSpotlights(LocalDate date) {
        return compute(date, OmdbGate.homeRequest(omdbCircuit()));
    }

    /**
     * 23시 스케줄러 워밍용. {@link #getSpotlights} 와 같은 캐시 항목을 채우며, 다른 점은 OMDb 서킷이 HALF_OPEN 이면
     * 시험 호출을 쓴다는 것 하나다. 상세 화면 트래픽이 없어 서킷이 HALF_OPEN 에 머물러도 워밍이 매번 폴백하지 않게 한다.
     *
     * <p>HALF_OPEN 에서 부르는 OMDb 호출 수는 {@code permittedNumberOfCallsInHalfOpenState} 를 넘지 않는다.
     * 시험 호출이 끝나 서킷이 CLOSED 가 되면 평소처럼 계속 고르고, OPEN 이 되면 멈춰 폴백한다.
     * 다른 요청이 시험 허가를 먼저 가져가 {@code CallNotPermittedException} 이 나면 그 후보는 평점 없이 탈락하는데,
     * 그 경우에도 허용 수만큼만 시도하고 멈춘다. OPEN·FORCED_OPEN 은 홈 요청과 같이 외부 호출 없이 폴백한다.
     */
    @Cacheable(value = "todaySpotlight", key = "#date.toString()", unless = SKIP_PARTIAL_WHILE_CIRCUIT_NOT_CLOSED)
    public List<SpotlightDto> warmSpotlights(LocalDate date) {
        CircuitBreaker circuit = omdbCircuit();
        return compute(date, OmdbGate.warmup(circuit,
                circuit.getCircuitBreakerConfig().getPermittedNumberOfCallsInHalfOpenState()));
    }

    private List<SpotlightDto> compute(LocalDate date, OmdbGate gate) {
        // 날짜가 일치하는 이력만 쓴다. 23:00 워밍이 저장한 내일 이력이 오늘로 보이면 안 된다.
        Optional<SpotlightHistory> existing = spotlightHistoryRepository.findFirstBySelectedAtOrderByIdAsc(date);
        if (existing.isPresent()) {
            // 그 날짜 이력이 이미 있으면 (캐시 eviction 케이스) — 재저장 없이 보조 슬라이드만 추가
            return buildListFromExisting(existing.get(), gate);
        }
        SpotlightHistory previous = spotlightHistoryRepository
                .findFirstBySelectedAtBeforeOrderBySelectedAtDescIdDesc(date).orElse(null);
        return fetchSaveAndBuildList(date, previous, gate);
    }

    // ── 기존 DB 레코드를 첫 슬라이드로, 나머지는 품질 검증 후 보조 픽업 ─────────
    private List<SpotlightDto> buildListFromExisting(SpotlightHistory primary, OmdbGate gate) {
        List<SpotlightDto> result = new ArrayList<>();
        result.add(SpotlightDto.from(primary, images));
        if (!gate.mayCall()) {
            log.debug("[Spotlight] OMDb 를 부를 수 없어(서킷 {}) 보조 슬라이드 없이 저장된 이력만 씀", gate.state());
            return result;
        }
        try {
            int totalPages = fetchTotalPages();
            Set<Long> usedIds = new HashSet<>();
            usedIds.add(primary.getTmdbId());

            for (int i = 0; i < SLIDE_COUNT - 1; i++) {
                MovieWithRatings mwr = pickOneQualified(totalPages, usedIds, gate);
                if (mwr == null) break;
                result.add(toSpotlightDto(mwr));
            }
        } catch (Exception e) {
            log.warn("Companion spotlight fetch failed: {}", e.getMessage());
        }
        return result;
    }

    // ── 품질 통과 영화 3개 픽, 첫 번째만 DB 저장 ────────────────────────────
    private List<SpotlightDto> fetchSaveAndBuildList(LocalDate today, SpotlightHistory fallback, OmdbGate gate) {
        if (!gate.mayCall()) {
            log.debug("[Spotlight] OMDb 를 부를 수 없어(서킷 {}) 새로 고르지 않고 이전 이력으로 폴백", gate.state());
            return fallback != null ? List.of(SpotlightDto.from(fallback, images)) : List.of();
        }
        try {
            int totalPages = fetchTotalPages();
            Set<Long> usedIds = new HashSet<>();
            List<SpotlightDto> result = new ArrayList<>(SLIDE_COUNT);

            for (int i = 0; i < SLIDE_COUNT; i++) {
                MovieWithRatings mwr = pickOneQualified(totalPages, usedIds, gate);
                if (mwr == null) {
                    log.warn("[Spotlight] slot {} 건너뜀: 품질 조건을 만족하는 영화를 찾지 못함", i);
                    break;
                }

                if (i == 0) {
                    // 첫 번째 슬라이드만 DB에 이력 저장. 그사이 다른 요청이 저장했으면 그 이력을 쓴다.
                    SpotlightHistory saved = saveIfAbsent(today, mwr);
                    usedIds.add(saved.getTmdbId());
                    result.add(SpotlightDto.from(saved, images));
                } else {
                    result.add(toSpotlightDto(mwr));
                }
            }

            if (result.isEmpty()) {
                return fallback != null ? List.of(SpotlightDto.from(fallback, images)) : List.of();
            }
            return result;

        } catch (Exception e) {
            log.warn("Spotlight fetch failed, using fallback: {}", e.getMessage());
            return fallback != null ? List.of(SpotlightDto.from(fallback, images)) : List.of();
        }
    }

    /** 같은 날짜 이력이 없을 때만 저장하고, 이미 있으면 그 이력을 돌려준다(동시 캐시 미스·워밍과 요청이 겹칠 때). */
    private SpotlightHistory saveIfAbsent(LocalDate date, MovieWithRatings mwr) {
        saveLock.lock();
        try {
            Optional<SpotlightHistory> existing = spotlightHistoryRepository.findFirstBySelectedAtOrderByIdAsc(date);
            if (existing.isPresent()) {
                log.info("[Spotlight] {} 이력이 이미 있어 새로 저장하지 않음", date);
                return existing.get();
            }
            return spotlightHistoryRepository.save(
                    SpotlightHistory.builder()
                            .tmdbId(mwr.item().id())
                            .imdbId(mwr.imdbId())
                            .title(mwr.item().title())
                            .originalTitle(mwr.item().originalTitle())
                            .posterPath(mwr.item().posterPath())
                            .backdropPath(mwr.item().backdropPath())
                            .releaseYear(toReleaseYear(mwr.item().releaseDate()))
                            .overview(mwr.item().overview())
                            .tmdbRating(mwr.item().voteAverage())
                            .rtScore(mwr.rtScore())
                            .selectedAt(date)
                            .build()
            );
        } finally {
            saveLock.unlock();
        }
    }

    // ── page 1 호출로 total_pages 확인 ────────────────────────────────────
    private int fetchTotalPages() {
        try {
            int pages = tmdbClient.discoverHighRated(1).totalPages();
            return Math.min(TMDB_MAX_PAGES, Math.max(1, pages));
        } catch (Exception e) {
            log.warn("[Spotlight] total_pages 조회 실패, 기본값 3 사용: {}", e.getMessage());
            return 3;
        }
    }

    /**
     * total_pages 범위에서 랜덤 페이지를 골라 품질 조건을 통과한 영화 한 편을 반환한다.
     *
     * <p>품질 기준 (셋 중 하나 이상 충족):
     * <ul>
     *   <li>IMDb 평점 &gt; 7.5</li>
     *   <li>Rotten Tomatoes &gt; 60%</li>
     *   <li>Metacritic &gt; 75</li>
     * </ul>
     *
     * @param totalPages TMDB discover 응답의 총 페이지 수
     * @param usedIds    이미 선택된 tmdbId 집합 (중복 방지, 이 메서드 내에서 추가됨)
     * @param gate       이번 호출 경로에서 OMDb 를 불러도 되는지 판단한다
     * @return 품질 통과 영화 데이터, 모든 재시도 실패 또는 OMDb 를 더 부를 수 없으면 null
     */
    private MovieWithRatings pickOneQualified(int totalPages, Set<Long> usedIds, OmdbGate gate) {
        for (int attempt = 0; attempt < MAX_PAGE_TRIES; attempt++) {
            if (!gate.mayCall()) {
                log.debug("[Spotlight] OMDb 를 부를 수 없어(서킷 {}) 후보 탐색을 멈춤", gate.state());
                return null;
            }
            int page = ThreadLocalRandom.current().nextInt(1, totalPages + 1);
            List<TmdbDiscoverItem> pool;
            try {
                pool = tmdbClient.discoverHighRated(page).results();
            } catch (Exception e) {
                log.warn("[Spotlight] discoverHighRated page={} 실패 (attempt {}): {}",
                        page, attempt + 1, e.getMessage());
                continue;
            }

            List<TmdbDiscoverItem> shuffled = new ArrayList<>(pool);
            Collections.shuffle(shuffled, ThreadLocalRandom.current());

            for (TmdbDiscoverItem item : shuffled) {
                if (!usedIds.add(item.id())) continue; // 이미 선택된 영화 건너뜀
                // OMDb 를 더 부를 수 없으면 남은 후보는 모두 평점 없이 탈락하므로 TMDB 상세 조회도 하지 않는다.
                if (!gate.mayCall()) {
                    log.debug("[Spotlight] OMDb 를 부를 수 없어(서킷 {}) 후보 탐색을 멈춤", gate.state());
                    return null;
                }

                String imdbId = fetchImdbId(item.id());
                List<OmdbRating> ratings = List.of();
                if (imdbId != null) {
                    gate.beforeCall();
                    ratings = fetchAllRatings(imdbId);
                }

                if (meetsQualityThreshold(ratings)) {
                    log.debug("[Spotlight] 품질 통과: id={} title='{}'", item.id(), item.title());
                    return new MovieWithRatings(item, imdbId, extractRtScore(ratings));
                }
                log.debug("[Spotlight] 품질 미달로 제외: id={} title='{}'", item.id(), item.title());
            }
        }
        log.warn("[Spotlight] {}번 시도 후 품질 조건을 만족하는 영화를 찾지 못함", MAX_PAGE_TRIES);
        return null;
    }

    // ── MovieWithRatings → SpotlightDto 변환 ──────────────────────────────
    private SpotlightDto toSpotlightDto(MovieWithRatings mwr) {
        TmdbDiscoverItem item = mwr.item();
        return new SpotlightDto(
                item.id(), item.title(), item.originalTitle(),
                item.posterPath(), item.backdropPath(),
                images.poster(item.posterPath(), PosterSize.W500),
                images.backdrop(item.backdropPath(), PosterSize.W1280),
                toReleaseYear(item.releaseDate()), item.overview(),
                item.voteAverage(), mwr.rtScore()
        );
    }

    // ── OMDB 전체 평점 목록 조회 ───────────────────────────────────────────
    private List<OmdbRating> fetchAllRatings(String imdbId) {
        try {
            return omdbClient.getRatings(imdbId);
        } catch (Exception e) {
            log.warn("[Spotlight] OMDB ratings 조회 실패 imdbId={}: {}", imdbId, e.getMessage());
            return List.of();
        }
    }

    /**
     * IMDb &gt; 7.5 OR Rotten Tomatoes &gt; 60 OR Metacritic &gt; 75 중 하나 이상 충족 시 true.
     * 세 기관 모두 점수가 없으면 false (= 다시 픽 대상).
     */
    private static boolean meetsQualityThreshold(List<OmdbRating> ratings) {
        for (OmdbRating r : ratings) {
            switch (r.source()) {
                case "IMDb" -> {
                    try {
                        double score = Double.parseDouble(r.value().split("/")[0].trim());
                        if (score > 7.5) return true;
                    } catch (NumberFormatException ignored) {}
                }
                case "Rotten Tomatoes" -> {
                    try {
                        int score = Integer.parseInt(r.value().replace("%", "").trim());
                        if (score > 60) return true;
                    } catch (NumberFormatException ignored) {}
                }
                case "Metacritic" -> {
                    try {
                        int score = Integer.parseInt(r.value().split("/")[0].trim());
                        if (score > 75) return true;
                    } catch (NumberFormatException ignored) {}
                }
                default -> {}
            }
        }
        return false;
    }

    // ── 평점 목록에서 Rotten Tomatoes 점수만 추출 ─────────────────────────
    private static String extractRtScore(List<OmdbRating> ratings) {
        return ratings.stream()
                .filter(r -> "Rotten Tomatoes".equals(r.source()))
                .map(OmdbRating::value)
                .findFirst()
                .orElse(null);
    }

    /**
     * OMDb 서킷이 CLOSED 인지. {@code @Cacheable(unless)}({@code #root.target}) 가 쓰며, CLOSED 가 아닐 때 나온
     * 덜 채워진 결과는 캐시하지 않는다. 워밍이 HALF_OPEN 시험 호출로 서킷을 닫았으면 그 결과는 캐시된다.
     */
    public boolean isOmdbCircuitClosed() {
        return omdbCircuit().getState() == CircuitBreaker.State.CLOSED;
    }

    private CircuitBreaker omdbCircuit() {
        return circuitBreakerRegistry.circuitBreaker(OmdbClient.INSTANCE);
    }

    /**
     * 한 번의 스포트라이트 계산 동안 OMDb 를 불러도 되는지 판단한다. 호출 경로마다 새로 만들어 인자로 넘긴다.
     *
     * <ul>
     *   <li>CLOSED: 부른다.</li>
     *   <li>HALF_OPEN: 홈 요청은 부르지 않는다. 워밍은 {@code halfOpenCallsLeft} 만큼만 부른다.</li>
     *   <li>OPEN·FORCED_OPEN 등 그 밖의 상태: 부르지 않는다(불러도 호출이 거절돼 빈 평점으로 모든 후보가 탈락한다).</li>
     * </ul>
     */
    private static final class OmdbGate {

        private final CircuitBreaker circuit;
        /** 서킷이 HALF_OPEN 일 때 이 계산이 더 부를 수 있는 OMDb 호출 수. 홈 요청은 0. */
        private int halfOpenCallsLeft;

        private OmdbGate(CircuitBreaker circuit, int halfOpenCallsLeft) {
            this.circuit = circuit;
            this.halfOpenCallsLeft = halfOpenCallsLeft;
        }

        static OmdbGate homeRequest(CircuitBreaker circuit) {
            return new OmdbGate(circuit, 0);
        }

        static OmdbGate warmup(CircuitBreaker circuit, int permittedCallsInHalfOpen) {
            return new OmdbGate(circuit, Math.max(0, permittedCallsInHalfOpen));
        }

        CircuitBreaker.State state() {
            return circuit.getState();
        }

        boolean mayCall() {
            return switch (circuit.getState()) {
                case CLOSED -> true;
                case HALF_OPEN -> halfOpenCallsLeft > 0;
                default -> false;
            };
        }

        /** OMDb 를 부르기 직전에 호출한다. HALF_OPEN 에서 부르는 호출만 몫에서 뺀다. */
        void beforeCall() {
            if (circuit.getState() == CircuitBreaker.State.HALF_OPEN) {
                halfOpenCallsLeft--;
            }
        }
    }

    private String fetchImdbId(Long tmdbId) {
        try {
            TmdbMovieDetail detail = tmdbClient.getMovieDetail(tmdbId);
            return detail != null ? detail.imdbId() : null;
        } catch (Exception e) {
            log.warn("[Spotlight] TMDB detail 조회 실패 id={}: {}", tmdbId, e.getMessage());
            return null;
        }
    }

    private static String toReleaseYear(String releaseDate) {
        return releaseDate != null && releaseDate.length() >= 4
                ? releaseDate.substring(0, 4) : null;
    }
}
