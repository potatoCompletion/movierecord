import { Link } from 'react-router';
import { useGetHomeRecentRecords, useGetHomeTopRatings } from '../../api/generated/home/home';
import type { HomeRecentRecord, HomeTopRating } from '../../api/generated/model';
import { Skeleton } from '../../components/Skeleton/Skeleton';
import { detailHref } from '../../lib/contentLinks';
import { formatCount, formatDotMonthDay, formatRating } from '../../lib/format';
import { safeImageUrl } from '../../lib/imageUrl';
import { HomeSection, SectionNote } from './HomeSection';
import { SectionRetry } from './SectionRetry';
import styles from './HomePage.module.css';

/** 이 주의 무라벨 명화(최근 7일 평균 평점 상위 3편). 무라벨 사용자의 별점이라 금색 별을 쓴다. */
export function TopRatingsSection() {
  const query = useGetHomeTopRatings();
  return (
    <HomeSection id="home-top-ratings" title="이 주의 무라벨 명화" subtitle="이번 주 무라벨 사용자들의 PICK은?" busy={query.isPending}>
      {query.isPending ? (
        <ListSkeleton rows={3} />
      ) : query.isError ? (
        <SectionRetry what="이 주의 명화" query={query} />
      ) : query.data.length === 0 ? (
        <SectionNote>이번 주에 남겨진 평점이 아직 없어요.</SectionNote>
      ) : (
        <ol className={styles.ranking}>
          {query.data.map((item) => (
            <li key={`${String(item.rank)}-${String(item.tmdbId)}`}>
              <TopRatingRow item={item} />
            </li>
          ))}
        </ol>
      )}
    </HomeSection>
  );
}

function TopRatingRow({ item }: { item: HomeTopRating }) {
  const src = safeImageUrl(item.posterUrl);
  // 행 안 글이 여러 조각이라 읽는 순서·구분을 정해 이름으로 준다.
  const label = `${String(item.rank)}위 ${item.title}, 평균 별점 ${formatRating(item.averageRating)}, 감상평 ${formatCount(item.reviewCount)}개`;
  const body = (
    <>
      <span className={styles.rankingNumber} aria-hidden="true">
        {item.rank}
      </span>
      <span className={styles.rankingPoster}>
        {src ? (
          <img src={src} alt="" loading="lazy" decoding="async" width={342} height={513} />
        ) : (
          // 작은 포스터라 제목을 찍지 않는다(옆에 제목이 있다).
          <span className={styles.tileFallback} aria-hidden="true" />
        )}
      </span>
      <span className={styles.rankingBody}>
        <span className={styles.rankingTitle}>{item.title}</span>
        <span className={styles.rankingMeta}>
          <span className={styles.murabelRating}>{`★ ${formatRating(item.averageRating)}`}</span>
          <span>{`감상평 ${formatCount(item.reviewCount)}개`}</span>
        </span>
      </span>
    </>
  );
  // 저장된 작품 종류가 movie·tv 가 아니면 링크를 만들지 않는다(서버가 mediaType 을 null 로 준다).
  return item.mediaType ? (
    <Link className={styles.rankingRow} to={detailHref(item.mediaType, item.tmdbId)} aria-label={label}>
      {body}
    </Link>
  ) : (
    <div className={styles.rankingRow} role="group" aria-label={label}>
      {body}
    </div>
  );
}

/** 최근 감상평 4건. 감상평 상세(/records/{id})와 목록(/records)은 아직 서버 렌더링 화면이라 일반 링크다. */
export function RecentRecordsSection() {
  const query = useGetHomeRecentRecords();
  return (
    <HomeSection
      id="home-recent-records"
      title="최근 감상평"
      subtitle="방금 누군가의 마음을 통과한 영화들"
      action={
        <a className={styles.moreLink} href="/records">
          감상평 더 보기
        </a>
      }
      busy={query.isPending}
    >
      {query.isPending ? (
        <ListSkeleton rows={4} grid />
      ) : query.isError ? (
        <SectionRetry what="최근 감상평" query={query} />
      ) : query.data.length === 0 ? (
        <SectionNote>아직 남겨진 감상평이 없어요.</SectionNote>
      ) : (
        <ul className={styles.reviews}>
          {query.data.map((record) => (
            <li key={record.id}>
              <ReviewStub record={record} />
            </li>
          ))}
        </ul>
      )}
    </HomeSection>
  );
}

/** 감상평 한 장. 사용자가 쓴 말(한줄평·좋았던 점)은 명조로, 텍스트로만 그린다. */
function ReviewStub({ record }: { record: HomeRecentRecord }) {
  const src = safeImageUrl(record.posterUrl);
  const date = formatDotMonthDay(record.createdDate);
  const initial = Array.from(record.nickname)[0] ?? '?';
  return (
    <a className={styles.review} href={`/records/${String(record.id)}`}>
      <span className={styles.reviewPoster}>
        {src ? (
          <img src={src} alt="" loading="lazy" decoding="async" width={342} height={513} />
        ) : (
          // 작은 포스터라 제목을 찍지 않는다(옆에 제목이 있다).
          <span className={styles.tileFallback} aria-hidden="true" />
        )}
      </span>
      <span className={styles.reviewBody}>
        <span className={styles.reviewHead}>
          <span className={styles.avatar} aria-hidden="true">
            {initial}
          </span>
          <span className={styles.reviewNick}>{record.nickname}</span>
          {date && (
            <time className={styles.reviewDate} dateTime={record.createdDate}>
              {date}
            </time>
          )}
        </span>
        <span className={styles.reviewTitle}>{record.title}</span>
        {record.rating != null && (
          <span className={styles.murabelRating}>
            <span aria-hidden="true">{`★ ${formatRating(record.rating)}`}</span>
            <span className="visually-hidden">{`별점 ${formatRating(record.rating)}`}</span>
          </span>
        )}
        {record.oneLiner && <span className={styles.reviewQuote}>{record.oneLiner}</span>}
        {record.goodPoints && <span className={styles.reviewGood}>{record.goodPoints}</span>}
      </span>
    </a>
  );
}

function ListSkeleton({ rows, grid = false }: { rows: number; grid?: boolean }) {
  return (
    <div className={grid ? styles.reviews : styles.ranking} aria-hidden="true">
      {Array.from({ length: rows }, (_, index) => (
        <Skeleton key={index} className={grid ? styles.reviewSkeleton : styles.rankingSkeleton} />
      ))}
    </div>
  );
}
