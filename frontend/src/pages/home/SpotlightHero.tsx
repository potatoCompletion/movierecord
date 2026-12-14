import { useEffect, useState, type FocusEvent, type PointerEvent } from 'react';
import { Link } from 'react-router';
import { useGetHomeSpotlights } from '../../api/generated/home/home';
import type { HomeSpotlight } from '../../api/generated/model';
import buttonStyles from '../../components/Button/Button.module.css';
import { Skeleton } from '../../components/Skeleton/Skeleton';
import { detailHref } from '../../lib/contentLinks';
import { formatRating } from '../../lib/format';
import { safeImageUrl } from '../../lib/imageUrl';
import { usePrefersReducedMotion } from '../../lib/usePrefersReducedMotion';
import styles from './SpotlightHero.module.css';

/** 자동 전환 간격(design-direction 2-8: 8초). 5초를 넘게 움직이므로 정지 버튼을 둔다(WCAG 2.2.2). */
export const SPOTLIGHT_INTERVAL_MS = 8000;

/**
 * 오늘의 스포트라이트. 불러오는 중에는 자리를 잡아 두고, 비었거나 실패하면 그리지 않는다
 * (서버 렌더링 홈처럼 섹션을 숨긴다. 맨 위라 빈 틀을 남기지 않는다).
 */
export function SpotlightHero() {
  const query = useGetHomeSpotlights();
  if (query.isPending) return <HeroSkeleton />;
  if (query.isError || query.data.length === 0) return null;
  // 다시 받은 목록이 바뀌면(편수가 줄어든 경우 등) 캐러셀 상태를 새로 시작한다.
  return <HeroCarousel key={query.data.map((slide) => slide.tmdbId).join(',')} slides={query.data} />;
}

/** 이 요소에 포커스가 들어와도 자동 넘김을 멈추지 않는다(정지·재시작 버튼 자신). */
const TOGGLE_ATTR = 'data-spotlight-toggle';

/**
 * 자동 넘김 규칙(WAI-ARIA APG carousel):
 * - 사용자가 멈추면(정지 버튼, 또는 키보드·클릭으로 캐러셀 안 링크·점 버튼에 포커스) 그대로 멈춰 있고, 정지·재시작 버튼으로만 다시 시작한다.
 *   포커스가 나간다고 저절로 다시 돌지 않는다. 버튼 문구는 이 상태(stopped)를 따른다.
 * - 마우스를 올린 동안과 탭이 가려진 동안은 잠시 멈췄다가 벗어나면 이어서 돈다(버튼 문구는 그대로).
 *   터치는 mouseleave 가 오지 않아 멈춘 채 남으므로 마우스 포인터만 센다.
 * - 정지·재시작 버튼 자신은 포커스로 멈추지 않는다. 버튼을 누를 때 포커스가 먼저 와서 상태가 뒤집히지 않게 하기 위해서다.
 */

function HeroCarousel({ slides }: { slides: HomeSpotlight[] }) {
  const reducedMotion = usePrefersReducedMotion();
  const [requestedIndex, setIndex] = useState(0);
  const [stopped, setStopped] = useState(false);
  const [hovering, setHovering] = useState(false);
  const pageHidden = usePageHidden();

  // 목록이 줄어 범위를 벗어나면 첫 장을 보인다(모든 슬라이드가 숨는 일이 없게).
  const index = requestedIndex < slides.length ? requestedIndex : 0;
  const canAutoplay = slides.length > 1 && !reducedMotion;
  const playing = canAutoplay && !stopped && !hovering && !pageHidden;
  const current = slides[index];

  useEffect(() => {
    if (!playing) return undefined;
    const timer = window.setTimeout(() => {
      setIndex((value) => (value + 1) % slides.length);
    }, SPOTLIGHT_INTERVAL_MS);
    return () => {
      window.clearTimeout(timer);
    };
  }, [playing, index, slides.length]);

  if (!current) return null;

  function handleFocus(event: FocusEvent<HTMLElement>) {
    if (!(event.target instanceof Element) || !event.target.closest(`[${TOGGLE_ATTR}]`)) setStopped(true);
  }

  function handlePointer(event: PointerEvent<HTMLElement>, entering: boolean) {
    if (event.pointerType === 'mouse') setHovering(entering);
  }

  return (
    <section
      className={styles.hero}
      aria-roledescription="carousel"
      aria-labelledby="home-spotlight-title"
      onPointerEnter={(event) => {
        handlePointer(event, true);
      }}
      onPointerLeave={(event) => {
        handlePointer(event, false);
      }}
      onFocus={handleFocus}
    >
      <div className={styles.stage}>
        {slides.map((slide, slideIndex) => {
          const backdrop = safeImageUrl(slide.backdropUrl);
          return backdrop ? (
            <img
              key={slide.tmdbId}
              className={styles.backdrop}
              data-active={slideIndex === index}
              src={backdrop}
              alt=""
              decoding="async"
              // 첫 화면의 가장 큰 이미지라 첫 장만 먼저 받는다.
              fetchPriority={slideIndex === 0 ? 'high' : 'low'}
              loading={slideIndex === 0 ? 'eager' : 'lazy'}
            />
          ) : null;
        })}

        <div className={styles.inner}>
          <div className={styles.posterStack}>
            {slides.map((slide, slideIndex) => (
              <HeroPoster key={slide.tmdbId} slide={slide} active={slideIndex === index} eager={slideIndex === 0} />
            ))}
          </div>

          <div className={styles.copy}>
            <h2 id="home-spotlight-title" className={styles.kicker}>
              오늘의 무라벨 스포트라이트
            </h2>
            {/* 자동 전환 중에는 바뀔 때마다 읽지 않고, 멈춘 뒤 사용자가 넘길 때만 알린다(APG carousel). */}
            <div className={styles.slides} aria-live={playing ? 'off' : 'polite'}>
              {slides.map((slide, slideIndex) => (
                <HeroSlide
                  key={slide.tmdbId}
                  slide={slide}
                  active={slideIndex === index}
                  label={`${String(slideIndex + 1)} / ${String(slides.length)}`}
                />
              ))}
            </div>
          </div>
        </div>

        {slides.length > 1 && (
          <div className={styles.controls}>
            {canAutoplay && (
              <button
                type="button"
                className={styles.playToggle}
                {...{ [TOGGLE_ATTR]: '' }}
                aria-label={stopped ? '스포트라이트 자동 넘김 다시 시작' : '스포트라이트 자동 넘김 멈춤'}
                onClick={() => {
                  setStopped((value) => !value);
                }}
              >
                {stopped ? <PlayIcon /> : <PauseIcon />}
              </button>
            )}
            <div className={styles.dots} role="group" aria-label="스포트라이트 고르기">
              {slides.map((slide, slideIndex) => (
                <button
                  key={slide.tmdbId}
                  type="button"
                  className={styles.dot}
                  aria-label={`${String(slideIndex + 1)}번째 스포트라이트: ${slide.title}`}
                  aria-current={slideIndex === index ? 'true' : undefined}
                  onClick={() => {
                    setIndex(slideIndex);
                  }}
                />
              ))}
            </div>
          </div>
        )}
      </div>
    </section>
  );
}

function HeroPoster({ slide, active, eager }: { slide: HomeSpotlight; active: boolean; eager: boolean }) {
  const poster = safeImageUrl(slide.posterUrl);
  return (
    <div className={styles.poster} data-active={active} aria-hidden="true">
      {poster ? (
        <img src={poster} alt="" width={500} height={750} decoding="async" loading={eager ? 'eager' : 'lazy'} />
      ) : (
        <span className={styles.posterFallback}>{slide.originalTitle ?? slide.title}</span>
      )}
    </div>
  );
}

/**
 * 슬라이드는 모두 같은 칸에 겹쳐 두고 지금 것만 보인다. 칸 높이가 가장 긴 슬라이드에 맞춰 고정되므로 넘길 때 아래 섹션이 밀리지 않는다.
 * 보이지 않는 슬라이드는 inert 로 포커스·스크린리더에서 뺀다.
 */
function HeroSlide({ slide, active, label }: { slide: HomeSpotlight; active: boolean; label: string }) {
  const hasTmdb = slide.tmdbRating != null;
  const hasRt = Boolean(slide.rtScore);
  return (
    <div
      className={styles.slide}
      role="group"
      aria-roledescription="slide"
      aria-label={label}
      data-active={active}
      inert={!active}
      aria-hidden={!active || undefined}
    >
      <h3 className={styles.title}>{slide.title}</h3>
      {(slide.originalTitle || slide.releaseYear) && (
        <p className={styles.original}>
          {slide.originalTitle && <span lang="en">{slide.originalTitle}</span>}
          {slide.releaseYear && <span>{slide.releaseYear}</span>}
        </p>
      )}
      {slide.overview && <p className={styles.overview}>{slide.overview}</p>}
      {(hasTmdb || hasRt) && (
        <dl className={styles.ratings}>
          {slide.tmdbRating != null && (
            <div>
              <dt>TMDB 평점</dt>
              <dd>{formatRating(slide.tmdbRating)}</dd>
            </div>
          )}
          {slide.rtScore && (
            <div>
              <dt>Rotten Tomatoes</dt>
              <dd>{slide.rtScore}</dd>
            </div>
          )}
        </dl>
      )}
      <Link
        className={`${buttonStyles.button ?? ''} ${styles.cta ?? ''}`}
        data-variant="primary"
        to={detailHref(slide.mediaType, slide.tmdbId)}
        aria-label={`${slide.title} 영화 정보 보기`}
      >
        영화 정보 보기
      </Link>
    </div>
  );
}

/** 탭이 가려져 있는지. 보이지 않는 동안에는 자동 전환을 멈춘다. */
function usePageHidden(): boolean {
  const [hidden, setHidden] = useState(() => typeof document !== 'undefined' && document.hidden);
  useEffect(() => {
    const update = () => {
      setHidden(document.hidden);
    };
    document.addEventListener('visibilitychange', update);
    return () => {
      document.removeEventListener('visibilitychange', update);
    };
  }, []);
  return hidden;
}

function HeroSkeleton() {
  return (
    <div className={styles.hero} aria-busy="true">
      <p role="status" className="visually-hidden">
        홈 화면을 불러오는 중이에요
      </p>
      <div className={styles.stage}>
        <div className={styles.inner}>
          <div className={styles.posterStack}>
            <Skeleton className={styles.posterSkeleton} />
          </div>
          <div className={`${styles.copy ?? ''} ${styles.copySkeleton ?? ''}`}>
            <Skeleton shape="text" style={{ width: '12rem' }} />
            <Skeleton shape="text" style={{ width: '70%', height: '2.75rem' }} />
            <Skeleton shape="text" style={{ width: '40%' }} />
            <Skeleton shape="text" style={{ width: '90%' }} />
            <Skeleton shape="text" style={{ width: '80%' }} />
          </div>
        </div>
      </div>
    </div>
  );
}

function PauseIcon() {
  return (
    <svg viewBox="0 0 24 24" width="16" height="16" fill="currentColor" aria-hidden="true" focusable="false">
      <rect x="6" y="5" width="4" height="14" rx="1" />
      <rect x="14" y="5" width="4" height="14" rx="1" />
    </svg>
  );
}

function PlayIcon() {
  return (
    <svg viewBox="0 0 24 24" width="16" height="16" fill="currentColor" aria-hidden="true" focusable="false">
      <path d="M8 5.5v13a1 1 0 0 0 1.5.86l10.4-6.5a1 1 0 0 0 0-1.72L9.5 4.64A1 1 0 0 0 8 5.5z" />
    </svg>
  );
}
