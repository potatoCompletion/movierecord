import { Link } from 'react-router';
import type { RecordSummary } from '../../api/generated/model';
import { recordHref } from '../../lib/contentLinks';
import { formatDotDate, formatRating } from '../../lib/format';
import { EmotionBadges } from '../EmotionBadges/EmotionBadges';
import { Skeleton } from '../Skeleton/Skeleton';
import { StubPoster } from './StubPoster';
import styles from './RecordStub.module.css';
import paper from './stubPaper.module.css';

interface RecordStubProps {
  record: RecordSummary;
  /** 여러 사람의 기록을 함께 보일 때만 작성자를 적는다. */
  showAuthor: boolean;
  /** 상세로 넘길 history state */
  linkState?: unknown;
}

/**
 * 감상 기록 한 장(design-direction 4-4 "티켓 보관함"의 목록 행). 스텁 전체가 상세로 가는 링크 하나다.
 * 사용자가 쓴 글은 텍스트로만 그린다.
 */
export function RecordStub({ record, showAuthor, linkState }: RecordStubProps) {
  return (
    <Link className={styles.link} to={recordHref(record.id)} state={linkState}>
      <span className={`${paper.ticket} ${styles.ticket}`} data-emotion={record.emotions[0]}>
        <span className={`${paper.posterPart} ${styles.posterPart}`}>
          <StubPoster url={record.thumbnailUrl} />
        </span>
        <span className={`${paper.bodyPart} ${styles.body}`}>
          <span className={styles.title}>{record.title}</span>{' '}
          <span className={styles.rating}>
            <span className={styles.star} aria-hidden="true">
              ★
            </span>
            <span className="visually-hidden">별점 </span>
            {formatRating(record.rating)}
          </span>{' '}
          {record.oneLiner && <span className={styles.oneLiner}>{record.oneLiner}</span>}{' '}
          <span className={styles.foot}>
            <EmotionBadges emotions={record.emotions} />{' '}
            <span className={styles.meta}>
              <span className="visually-hidden">감상일 </span>
              <time dateTime={record.watchedDate}>{formatDotDate(record.watchedDate)}</time>{' '}
              {showAuthor && (
                <span className={styles.author}>
                  <span className="visually-hidden">작성자 </span>
                  {record.nickname}
                </span>
              )}
            </span>
          </span>
        </span>
      </span>
    </Link>
  );
}

/** 스텁과 같은 높이의 자리 예약. */
export function RecordStubSkeleton() {
  return <Skeleton className={styles.skeleton} />;
}
