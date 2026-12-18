import { ViewTransition, type ReactNode } from 'react';
import { Link, useLocation } from 'react-router';
import type {
  ContentMediaType,
  ContentRecordItem,
  ExternalRating,
  MurabelSummary,
} from '../../api/generated/model';
import { useCurrentUser } from '../../auth/session';
import { ButtonRouterLink } from '../../components/Button/Button';
import { DetailHero, type DetailHeroMeta } from '../../components/DetailHero/DetailHero';
import { MediaTypeBadge } from '../../components/MediaTypeBadge/MediaTypeBadge';
import { Skeleton } from '../../components/Skeleton/Skeleton';
import { loginHrefReturningTo, recordFormHref, recordHref } from '../../lib/contentLinks';
import { formatCount, formatDotDate, formatRating } from '../../lib/format';
import { POSTER_TRANSITION_CLASS, sameImageFile, type PosterTransition } from '../../lib/posterTransition';
import styles from './ContentPage.module.css';

/**
 * 상세 본문과 따로 불러오는 OMDb 평점(IMDb, 로튼 토마토, 메타크리틱). 불러오는 중이면 `'loading'`, 받았으면 목록이다.
 * 요청이 실패해도 빈 목록으로 본다(부가 정보라 안내 없이 자리만 접는다).
 */
export type LazyRatings = 'loading' | readonly ExternalRating[];

/** 외부 평점 쿼리 상태를 {@link LazyRatings}로 바꾼다. */
export function toLazyRatings(query: {
  isPending: boolean;
  isError: boolean;
  data?: readonly ExternalRating[];
}): LazyRatings {
  if (query.isPending) return 'loading';
  return query.isError ? [] : (query.data ?? []);
}

/** 영화·TV 상세 화면이 그리는 값. 두 API 응답(movie, tv)을 이 모양으로 맞춘다. */
export interface ContentDetailModel {
  mediaType: ContentMediaType;
  tmdbId: number;
  title: string;
  originalTitle: string | null | undefined;
  tagline: string | null | undefined;
  overview: string | null | undefined;
  posterPath: string | null | undefined;
  posterUrl: string | null | undefined;
  backdropUrl: string | null | undefined;
  meta: readonly DetailHeroMeta[];
  /** 상세 본문의 TMDB 평점. OMDb 평점은 {@link ContentDetailProps.lazyRatings}로 따로 받는다. */
  ratings: readonly ExternalRating[];
  murabel: MurabelSummary;
  records: readonly ContentRecordItem[];
}

interface ContentDetailProps {
  content: ContentDetailModel;
  /** 따로 불러오는 OMDb 평점. TMDB 평점 뒤에 붙인다. */
  lazyRatings: LazyRatings;
  /** 히어로 행동 줄의 마지막 자리(영화의 예매하기). */
  extraAction?: ReactNode;
  /** 홈 포스터를 눌러 왔을 때 넘겨받은 포스터 전환 값(lib/posterTransition). 없으면 지금과 같다. */
  carried?: PosterTransition | null;
}

export function ContentDetail({ content, lazyRatings, extraAction, carried = null }: ContentDetailProps) {
  const subtitle = content.originalTitle && content.originalTitle !== content.title ? content.originalTitle : null;
  // 홈 포스터와 같은 파일이면(크기만 다름) 이미 받아 스켈레톤에 그린 홈 포스터를 계속 써, 바뀔 때 다시 받거나 깜빡이지 않게 한다.
  const carriedPoster = carried !== null && sameImageFile(carried.posterUrl, content.posterUrl) ? carried : null;

  return (
    <article>
      <title>{`${content.title} — 무라벨`}</title>
      <DetailHero
        variant={content.mediaType}
        title={content.title}
        subtitle={subtitle}
        tagline={content.tagline}
        eyebrow={<MediaTypeBadge mediaType={content.mediaType} />}
        imageUrl={carriedPoster?.posterUrl ?? content.posterUrl}
        imageAlt={`${content.title} 포스터`}
        imageTransitionName={carriedPoster?.name}
        backdropUrl={content.backdropUrl}
        meta={content.meta}
        footer={
          <>
            <Ratings murabel={content.murabel} ratings={content.ratings} lazyRatings={lazyRatings} />
            <div className={styles.actions}>
              <RecordLink content={content} variant="primary" />
              {extraAction}
            </div>
          </>
        }
      >
        {content.overview && (
          <section className={styles.overview} aria-labelledby="overview-title">
            <h2 id="overview-title" className={styles.sectionTitle}>
              줄거리
            </h2>
            <p>{content.overview}</p>
          </section>
        )}
      </DetailHero>
      <Records content={content} />
    </article>
  );
}

const SOURCE_LABELS: Readonly<Record<string, string>> = {
  'Rotten Tomatoes': '로튼 토마토',
  Metacritic: '메타크리틱',
};

/** 불러오는 중에 잡아 두는 OMDb 배지 자리. 보통 오는 세 배지(IMDb, 로튼 토마토, 메타크리틱)의 대략적인 너비다. */
const PLACEHOLDER_WIDTHS = ['6.5rem', '7.5rem', '8rem'] as const;

interface RatingsProps {
  murabel: MurabelSummary;
  ratings: readonly ExternalRating[];
  lazyRatings: LazyRatings;
}

/**
 * 무라벨 평점만 금색 별, 외부 평점은 중립색 배지 한 줄(design-direction 4-1).
 * TMDB 평점(본문)을 먼저 그리고, OMDb 평점은 오는 동안 같은 줄에 배지 모양 자리를 잡아 둔다(줄 높이가 바뀌지 않게).
 * 빈 목록이나 실패면 자리만 접는다.
 */
function Ratings({ murabel, ratings, lazyRatings }: RatingsProps) {
  const average = murabel.averageRating;
  const hasAverage = average !== null && average !== undefined;
  const count = `${formatCount(murabel.recordCount)}명`;
  const loading = lazyRatings === 'loading';
  const external = loading ? ratings : [...ratings, ...lazyRatings];

  return (
    <div className={styles.ratings}>
      <p className={styles.murabel}>
        <span className={styles.murabelLabel}>무라벨 평점</span>
        <span className={styles.murabelScore} data-empty={!hasAverage || undefined}>
          <span className={styles.star} aria-hidden="true">
            ★
          </span>
          {hasAverage ? (
            <>
              <span className={styles.scoreValue}>{formatRating(average)}</span>
              <span className={styles.scoreMax}>/5</span>
            </>
          ) : (
            <span className={styles.scoreValue}>
              <span aria-hidden="true">—</span>
              <span className="visually-hidden">아직 평점이 없어요</span>
            </span>
          )}
          <span className={styles.scoreCount}>({count})</span>
        </span>
      </p>
      {(external.length > 0 || loading) && (
        <ul className={styles.external} aria-label="외부 평점" aria-busy={loading || undefined}>
          {external.map((rating) => (
            <li key={rating.source} className={styles.badge}>
              <span className={styles.badgeSource}>{SOURCE_LABELS[rating.source] ?? rating.source}</span>
              <span className={styles.badgeValue}>
                {rating.value}
                {rating.maxScore && <span className={styles.badgeMax}>{rating.maxScore}</span>}
              </span>
              {rating.voteCount !== null && rating.voteCount !== undefined && (
                <span className={styles.badgeCount}>({formatCount(rating.voteCount)})</span>
              )}
            </li>
          ))}
          {loading && (
            <li className={styles.badgePlaceholder}>
              <span className="visually-hidden">외부 평점을 불러오는 중이에요</span>
              {PLACEHOLDER_WIDTHS.map((width) => (
                <Skeleton key={width} className={styles.badgeSkeleton} style={{ width }} />
              ))}
            </li>
          )}
        </ul>
      )}
    </div>
  );
}

/**
 * "감상평 남기기". 서버 렌더링 상세 화면과 같은 링크다: 로그인했으면 기록 작성 화면(작품 정보를 쿼리로 미리 채움),
 * 로그인하지 않았으면 로그인 화면(로그인 뒤 이 화면으로 돌아옴). 로그인 여부를 아직 모르면 작성 화면으로 보낸다
 * (작성 화면이 로그인을 확인해, 필요하면 로그인 화면으로 보내고 로그인 뒤 작성 화면으로 돌아온다).
 */
function RecordLink({ content, variant }: { content: ContentDetailModel; variant: 'primary' | 'secondary' }) {
  const { data: user } = useCurrentUser();
  const location = useLocation();
  const href =
    user === null
      ? loginHrefReturningTo(location.pathname + location.search)
      : recordFormHref({
          tmdbId: content.tmdbId,
          mediaType: content.mediaType,
          title: content.title,
          posterPath: content.posterPath,
        });
  return (
    <ButtonRouterLink variant={variant} to={href}>
      감상평 남기기
    </ButtonRouterLink>
  );
}

function Records({ content }: { content: ContentDetailModel }) {
  const { records } = content;
  return (
    <section className={styles.records} aria-labelledby="records-title">
      <div className={styles.sectionHeader}>
        <h2 id="records-title" className={styles.sectionTitle}>
          감상평 <span className={styles.count}>({formatCount(records.length)})</span>
        </h2>
      </div>
      {records.length === 0 ? (
        <p className={styles.empty}>아직 감상평이 없어요. 첫 번째 감상평을 남겨 보세요.</p>
      ) : (
        <ul className={styles.recordList}>
          {records.map((record) => (
            <li key={record.id}>
              <Link className={styles.record} to={recordHref(record.id)}>
                <span className={styles.recordHeader}>
                  <span className={styles.recordUser}>{record.nickname}</span>
                  <span className={styles.recordDate}>{formatDotDate(record.watchedDate)}</span>
                  <span className={styles.recordRating}>
                    <span aria-hidden="true">★ </span>
                    <span className="visually-hidden">평점 </span>
                    {formatRating(record.rating)}
                  </span>
                </span>
                {record.oneLiner && <span className={styles.recordOneLiner}>{record.oneLiner}</span>}
              </Link>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}

interface ContentSkeletonProps {
  label: string;
  /** 홈 포스터를 눌러 왔으면 그 포스터를 포스터 자리에 바로 그린다(같은 전환 안에서 짝이 되게). 없으면 지금과 같다. */
  carried?: PosterTransition | null;
}

export function ContentSkeleton({ label, carried = null }: ContentSkeletonProps) {
  return (
    <div aria-busy="true">
      <title>불러오는 중 — 무라벨</title>
      <p role="status" className="visually-hidden">
        {label}
      </p>
      <div className={styles.skeletonStage}>
        <div className={styles.skeletonInner}>
          {carried ? (
            <div className={styles.skeletonCarried}>
              <ViewTransition name={carried.name} default="none" share={POSTER_TRANSITION_CLASS}>
                {/* 불러오는 중 안내(status)가 따로 있고, 제목은 아직 모르므로 장식 이미지로 둔다. */}
                <img className={styles.skeletonCarriedImage} src={carried.posterUrl} alt="" width={342} height={513} />
              </ViewTransition>
            </div>
          ) : (
            <Skeleton className={styles.skeletonPoster} />
          )}
          <div className={styles.skeletonLines}>
            <Skeleton shape="text" style={{ width: '4rem' }} />
            <Skeleton shape="text" style={{ width: '60%', height: '2.5rem' }} />
            <Skeleton shape="text" style={{ width: '40%' }} />
            <Skeleton shape="text" style={{ width: '30%', height: '2rem' }} />
          </div>
        </div>
      </div>
    </div>
  );
}
