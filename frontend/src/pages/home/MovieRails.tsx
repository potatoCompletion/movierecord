import type { ReactNode } from 'react';
import { Link } from 'react-router';
import { useGetHomeBoxOffice, useGetHomeNowPlaying, useGetHomeUpcoming } from '../../api/generated/home/home';
import type { HomeBoxOfficeItem, HomeNowPlayingMovie, HomeUpcomingMovie } from '../../api/generated/model';
import { detailHref } from '../../lib/contentLinks';
import { ddayLabel, formatCount, formatDotMonthDay, formatMonthDay } from '../../lib/format';
import { safeImageUrl } from '../../lib/imageUrl';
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
              <BoxOfficeCard item={item} />
            </li>
          ))}
        </Rail>
      )}
    </HomeSection>
  );
}

function BoxOfficeCard({ item }: { item: HomeBoxOfficeItem }) {
  // TMDB 에서 같은 영화를 찾은 경우에만 상세로 링크한다(서버 렌더링 홈과 같음).
  const href = item.tmdbId != null && item.mediaType ? detailHref(item.mediaType, item.tmdbId) : null;
  return (
    <PosterTile
      href={href}
      title={item.title}
      posterUrl={item.posterUrl}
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
              <NowPlayingCard movie={movie} />
            </li>
          ))}
        </Rail>
      )}
    </HomeSection>
  );
}

function NowPlayingCard({ movie }: { movie: HomeNowPlayingMovie }) {
  return (
    <PosterTile
      href={detailHref('movie', movie.id)}
      title={displayTitleOf(movie.title, movie.originalTitle)}
      subtitle={movie.title?.trim() ? movie.originalTitle : null}
      posterUrl={movie.posterUrl}
      overlay={<span className={styles.posterBadge}>상영중</span>}
      badgeLabel="상영중"
    />
  );
}

/** 곧 개봉해요. D-day 는 서버가 요청 시점(Asia/Seoul)으로 계산했다. */
export function UpcomingSection() {
  const query = useGetHomeUpcoming();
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
              <UpcomingCard movie={movie} />
            </li>
          ))}
        </Rail>
      )}
    </HomeSection>
  );
}

function UpcomingCard({ movie }: { movie: HomeUpcomingMovie }) {
  const date = formatDotMonthDay(movie.releaseDate);
  return (
    <PosterTile
      href={detailHref('movie', movie.id)}
      title={displayTitleOf(movie.title, movie.originalTitle)}
      subtitle={movie.title?.trim() ? movie.originalTitle : null}
      posterUrl={movie.posterUrl}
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
  const { href, title, subtitle, posterUrl, overlay, labelPrefix, badgeLabel, meta, variant = 'plain' } = props;
  const displayTitle = title?.trim() || UNTITLED;
  const src = safeImageUrl(posterUrl);
  // 카드 안 글이 여러 조각이라 읽는 순서·구분을 정해 링크 이름으로 준다(예: "1위 마지막 상영, 누적 3,456,789명").
  const label = [labelPrefix ? `${labelPrefix} ${displayTitle}` : displayTitle, subtitle, badgeLabel, meta]
    .filter(Boolean)
    .join(', ');
  const body = (
    <>
      <span className={styles.tilePoster}>
        {src ? (
          // 같은 링크 안에 제목이 있으므로 포스터는 장식 이미지로 둔다.
          <img className={styles.tileImage} src={src} alt="" loading="lazy" decoding="async" width={342} height={513} />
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
    <Link className={styles.tile} data-variant={variant} to={href} aria-label={label}>
      {body}
    </Link>
  ) : (
    <div className={styles.tile} data-variant={variant}>
      {body}
    </div>
  );
}
