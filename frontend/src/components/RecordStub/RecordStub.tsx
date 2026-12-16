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

/** 티켓에 인쇄되는 값. 작성 중인 기록(미리보기)은 별점이 아직 없을 수 있다. */
export type StubTicketRecord = Pick<RecordSummary, 'title' | 'watchedDate' | 'thumbnailUrl' | 'emotions' | 'oneLiner'> & {
  rating: number | null;
};

interface StubTicketProps {
  record: StubTicketRecord;
  /** 적을 작성자. 없으면 적지 않는다. */
  author?: string | undefined;
}

/** 감상 기록 한 장의 티켓. 목록 행과 작성 화면의 미리보기가 함께 쓴다. 링크 안에도 들어가므로 span 으로만 그린다. */
export function StubTicket({ record, author }: StubTicketProps) {
  return (
    <span className={`${paper.ticket} ${styles.ticket}`} data-emotion={record.emotions[0]}>
      <span className={`${paper.posterPart} ${styles.posterPart}`}>
        <StubPoster url={record.thumbnailUrl} />
      </span>
      <span className={`${paper.bodyPart} ${styles.body}`}>
        <span className={styles.title}>{record.title}</span>{' '}
        {record.rating !== null && (
          <span className={styles.rating}>
            <span className={styles.star} aria-hidden="true">
              ★
            </span>
            <span className="visually-hidden">별점 </span>
            {formatRating(record.rating)}
          </span>
        )}{' '}
        {record.oneLiner && <span className={styles.oneLiner}>{record.oneLiner}</span>}{' '}
        <span className={styles.foot}>
          <EmotionBadges emotions={record.emotions} />{' '}
          <span className={styles.meta}>
            <span className="visually-hidden">감상일 </span>
            <time dateTime={record.watchedDate}>{formatDotDate(record.watchedDate)}</time>{' '}
            {author !== undefined && (
              <span className={styles.author}>
                <span className="visually-hidden">작성자 </span>
                {author}
              </span>
            )}
          </span>
        </span>
      </span>
    </span>
  );
}

/**
 * 감상 기록 한 장(design-direction 4-4 "티켓 보관함"의 목록 행). 스텁 전체가 상세로 가는 링크 하나다.
 * 사용자가 쓴 글은 텍스트로만 그린다.
 */
export function RecordStub({ record, showAuthor, linkState }: RecordStubProps) {
  return (
    <Link className={styles.link} to={recordHref(record.id)} state={linkState}>
      <StubTicket record={record} author={showAuthor ? record.nickname : undefined} />
    </Link>
  );
}

/** 스텁과 같은 높이의 자리 예약. */
export function RecordStubSkeleton() {
  return <Skeleton className={styles.skeleton} />;
}
