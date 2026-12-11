import { useEffect, useState, type FocusEvent } from 'react';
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
  return <HeroCarousel slides={query.data} />;
}

function HeroCarousel({ slides }: { slides: HomeSpotlight[] }) {
  const reducedMotion = usePrefersReducedMotion();
  const [index, setIndex] = useState(0);
  const [pausedByUser, setPausedByUser] = useState(false);
  const [hovering, setHovering] = useState(false);
  const [focusInside, setFocusInside] = useState(false);
  const pageHidden = usePageHidden();

  const canAutoplay = slides.length > 1 && !reducedMotion;
  const playing = canAutoplay && !pausedByUser && !hovering && !focusInside && !pageHidden;
  const current = slides[index] ?? slides[0];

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

  function handleBlur(event: FocusEvent<HTMLElement>) {
    if (!event.currentTarget.contains(event.relatedTarget)) setFocusInside(false);
  }

  return (
    <section
      className={styles.hero}
      aria-roledescription="carousel"
      aria-labelledby="home-spotlight-title"
      onMouseEnter={() => {
        setHovering(true);
      }}
      onMouseLeave={() => {
        setHovering(false);
      }}
      onFocus={() => {
        setFocusInside(true);
      }}
      onBlur={handleBlur}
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
            <div aria-live={playing ? 'off' : 'polite'}>
              {slides.map((slide, slideIndex) => (
                <HeroSlide
                  key={slide.tmdbId}
                  slide={slide}
                  hidden={slideIndex !== index}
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
                aria-label={pausedByUser ? '스포트라이트 자동 넘김 다시 시작' : '스포트라이트 자동 넘김 멈춤'}
                onClick={() => {
                  setPausedByUser((value) => !value);
                }}
              >
                {pausedByUser ? <PlayIcon /> : <PauseIcon />}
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

function HeroSlide({ slide, hidden, label }: { slide: HomeSpotlight; hidden: boolean; label: string }) {
  const hasTmdb = slide.tmdbRating != null;
  const hasRt = Boolean(slide.rtScore);
  return (
    <div className={styles.slide} role="group" aria-roledescription="slide" aria-label={label} hidden={hidden}>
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
          <div className={styles.copy}>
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
