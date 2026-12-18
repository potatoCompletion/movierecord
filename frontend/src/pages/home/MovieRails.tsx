import { ViewTransition, type ReactNode } from 'react';
import { Link } from 'react-router';
import { useGetHomeBoxOffice, useGetHomeNowPlaying, useGetHomeUpcoming } from '../../api/generated/home/home';
import type { HomeBoxOfficeItem, HomeNowPlayingMovie, HomeUpcomingMovie } from '../../api/generated/model';
import { detailHref } from '../../lib/contentLinks';
import { ddayLabel, formatCount, formatDotMonthDay, formatMonthDay } from '../../lib/format';
import { safeImageUrl } from '../../lib/imageUrl';
import {
  POSTER_TRANSITION_CLASS,
  posterTransitionName,
  posterTransitionState,
  usePosterTransitionScope,
} from '../../lib/posterTransition';
import { usePrefersReducedMotion } from '../../lib/usePrefersReducedMotion';
import { HomeSection, RailSkeleton, SectionNote } from './HomeSection';
import { SectionRetry } from './SectionRetry';
import { Rail } from './Rail';
import styles from './HomePage.module.css';

const UNTITLED = '제목 정보 없음';

/** 한국어 제목이 없거나 빈 문자열이면 원제를 쓴다. */
function displayTitleOf(title: string | null | undefined, originalTitle: string | null | undefined): string | null {
  return title?.trim() ? title : (originalTitle?.trim() ? originalTitle : null);
}

/** 박스오피스 TOP 10(KOBIS 전일). 순위가 이 섹션의 내용이라 순위 숫자를 가장 크게 둔다(design-direction 1-2). */
export function BoxOfficeSection() {
  const query = useGetHomeBoxOffice();
  const scope = usePosterTransitionScope();
  const baseDate = query.data?.baseDate;
  return (
    <HomeSection
      id="home-box-office"
      title="박스오피스 TOP 10"
      subtitle={baseDate ? `${formatMonthDay(baseDate)} 관객 수 기준 · 요즘은 이런 영화를 많이 봐요` : '요즘은 이런 영화를 많이 봐요'}
      busy={query.isPending}
    >
      {query.isPending ? (
        <RailSkeleton />
      ) : query.isError ? (
        <SectionRetry what="박스오피스" query={query} />
      ) : query.data.items.length === 0 ? (
        <SectionNote>지금은 박스오피스 순위를 보여 드릴 수 없어요. 잠시 뒤 다시 들러 주세요.</SectionNote>
      ) : (
        <Rail label="박스오피스 순위">
          {query.data.items.map((item) => (
            <li key={item.rank}>
              <BoxOfficeCard item={item} transitionName={posterTransitionName('box-office', scope, item.rank)} />
            </li>
          ))}
        </Rail>
      )}
    </HomeSection>
  );
}

function BoxOfficeCard({ item, transitionName }: { item: HomeBoxOfficeItem; transitionName: string }) {
  // TMDB 에서 같은 영화를 찾은 경우에만 상세로 링크한다(서버 렌더링 홈과 같음).
  const href = item.tmdbId != null && item.mediaType ? detailHref(item.mediaType, item.tmdbId) : null;
  return (
    <PosterTile
      href={href}
      title={item.title}
      posterUrl={item.posterUrl}
      transitionName={transitionName}
      variant="ranked"
      overlay={
        <span className={styles.rank} aria-hidden="true">
          {item.rank}
        </span>
      }
      labelPrefix={`${String(item.rank)}위`}
      meta={`누적 ${formatCount(item.audienceAccumulated)}명`}
    />
  );
}

/** 현재 상영작. 개봉 전 작품은 서버가 이미 뺐다. */
export function NowPlayingSection() {
  const query = useGetHomeNowPlaying();
  const scope = usePosterTransitionScope();
  return (
    <HomeSection id="home-now-playing" title="현재 상영작" subtitle="지금 극장에서 만날 수 있어요" busy={query.isPending}>
      {query.isPending ? (
        <RailSkeleton />
      ) : query.isError ? (
        <SectionRetry what="현재 상영작" query={query} />
      ) : query.data.length === 0 ? (
        <SectionNote>지금은 현재 상영작을 보여 드릴 수 없어요. 잠시 뒤 다시 들러 주세요.</SectionNote>
      ) : (
        <Rail label="현재 상영작 목록">
          {query.data.map((movie) => (
            <li key={movie.id}>
              <NowPlayingCard movie={movie} transitionName={posterTransitionName('now-playing', scope, movie.id)} />
            </li>
          ))}
        </Rail>
      )}
    </HomeSection>
  );
}

function NowPlayingCard({ movie, transitionName }: { movie: HomeNowPlayingMovie; transitionName: string }) {
  return (
    <PosterTile
      href={detailHref('movie', movie.id)}
      title={displayTitleOf(movie.title, movie.originalTitle)}
      subtitle={movie.title?.trim() ? movie.originalTitle : null}
      posterUrl={movie.posterUrl}
      transitionName={transitionName}
      overlay={<span className={styles.posterBadge}>상영중</span>}
      badgeLabel="상영중"
    />
  );
}

/** 곧 개봉해요. D-day 는 서버가 요청 시점(Asia/Seoul)으로 계산했다. */
export function UpcomingSection() {
  const query = useGetHomeUpcoming();
  const scope = usePosterTransitionScope();
  return (
    <HomeSection id="home-upcoming" title="곧 개봉해요" subtitle="또 어떤 영화들이 우리를 기다릴까요?" busy={query.isPending}>
      {query.isPending ? (
        <RailSkeleton />
      ) : query.isError ? (
        <SectionRetry what="개봉 예정작" query={query} />
      ) : query.data.length === 0 ? (
        <SectionNote>지금은 개봉 예정작을 보여 드릴 수 없어요. 잠시 뒤 다시 들러 주세요.</SectionNote>
      ) : (
        <Rail label="개봉 예정작 목록">
          {query.data.map((movie) => (
            <li key={movie.id}>
              <UpcomingCard movie={movie} transitionName={posterTransitionName('upcoming', scope, movie.id)} />
            </li>
          ))}
        </Rail>
      )}
    </HomeSection>
  );
}

function UpcomingCard({ movie, transitionName }: { movie: HomeUpcomingMovie; transitionName: string }) {
  const date = formatDotMonthDay(movie.releaseDate);
  return (
    <PosterTile
      href={detailHref('movie', movie.id)}
      title={displayTitleOf(movie.title, movie.originalTitle)}
      subtitle={movie.title?.trim() ? movie.originalTitle : null}
      posterUrl={movie.posterUrl}
      transitionName={transitionName}
      overlay={
        <span className={styles.posterBadge} data-tone={movie.reRelease ? 'rerelease' : 'dday'}>
          {ddayLabel(movie.ddays, movie.reRelease)}
        </span>
      }
      badgeLabel={ddayLabel(movie.ddays, movie.reRelease)}
      meta={date ? `${date} 개봉` : null}
    />
  );
}

interface PosterTileProps {
  /** null 이면 링크 없이 그린다. */
  href: string | null;
  title: string | null | undefined;
  subtitle?: string | null;
  posterUrl: string | null | undefined;
  /**
   * 상세 화면의 포스터 자리로 이어지는 전환의 이름(목록마다 다르다). 링크와 포스터가 있고 움직임 줄이기가 꺼져 있을 때만 쓴다.
   * 누르면 이 이름과 포스터 URL 을 링크 state 로 넘기고, 상세는 같은 이름의 `<ViewTransition>` 으로 포스터를 그린다.
   */
  transitionName?: string;
  /** 포스터 위에 얹는 것(순위 숫자, 상영중·D-day 배지). 링크 이름에는 badgeLabel 로 넣는다. */
  overlay?: ReactNode;
  /** 링크 이름 앞에 붙는 말(예: "1위") */
  labelPrefix?: string;
  /** 배지의 글(링크 이름 끝에 붙는다) */
  badgeLabel?: string;
  meta?: string | null;
  variant?: 'plain' | 'ranked';
}

/**
 * 홈 레일의 포스터 한 장. 카드는 떠오르지 않고 포스터가 빛으로 반응한다(PosterCard 와 같은 규칙).
 * 상세 화면은 SPA 라 라우터 Link 로 이동한다.
 */
function PosterTile(props: PosterTileProps) {
  const { href, title, subtitle, posterUrl, transitionName, overlay, labelPrefix, badgeLabel, meta, variant = 'plain' } = props;
  const displayTitle = title?.trim() || UNTITLED;
  const src = safeImageUrl(posterUrl);
  const reducedMotion = usePrefersReducedMotion();
  const transition = href && src && transitionName && !reducedMotion ? { name: transitionName, posterUrl: src } : null;
  // 카드 안 글이 여러 조각이라 읽는 순서·구분을 정해 링크 이름으로 준다(예: "1위 마지막 상영, 누적 3,456,789명").
  const label = [labelPrefix ? `${labelPrefix} ${displayTitle}` : displayTitle, subtitle, badgeLabel, meta]
    .filter(Boolean)
    .join(', ');
  const body = (
    <>
      <span className={styles.tilePoster}>
        {src ? (
          <TilePoster src={src} transitionName={transition?.name ?? null} />
        ) : (
          <span className={styles.tileFallback} aria-hidden="true">
            {displayTitle}
          </span>
        )}
        {overlay}
      </span>
      <span className={styles.tileTitle}>
        {/* 링크가 없으면 링크 이름(label)이 없으므로 순위 등 앞말을 숨김 글로 읽게 한다. */}
        {!href && labelPrefix && <span className="visually-hidden">{`${labelPrefix} `}</span>}
        {displayTitle}
      </span>
      {subtitle && <span className={styles.tileSub}>{subtitle}</span>}
      {meta && <span className={styles.tileMeta}>{meta}</span>}
    </>
  );
  return href ? (
    <Link
      className={styles.tile}
      data-variant={variant}
      to={href}
      state={transition ? posterTransitionState(transition.name, transition.posterUrl) : undefined}
      aria-label={label}
    >
      {body}
    </Link>
  ) : (
    <div className={styles.tile} data-variant={variant}>
      {body}
    </div>
  );
}

/**
 * 홈 포스터 이미지. 전환 이름이 있으면 `<ViewTransition>` 으로 감싸, 상세의 같은 이름 포스터와 짝일 때만 움직이게 한다
 * (나타남·사라짐·바뀜은 움직이지 않는다: default="none").
 */
function TilePoster({ src, transitionName }: { src: string; transitionName: string | null }) {
  // 같은 링크 안에 제목이 있으므로 포스터는 장식 이미지로 둔다.
  const image = <img className={styles.tileImage} src={src} alt="" loading="lazy" decoding="async" width={342} height={513} />;
  if (transitionName === null) return image;
  return (
    <ViewTransition name={transitionName} default="none" share={POSTER_TRANSITION_CLASS}>
      {image}
    </ViewTransition>
  );
}
