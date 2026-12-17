import { useEffect, useRef, type ReactNode } from 'react';
import { Link } from 'react-router';
import type { ListRecordsSort, RecordPage, RecordSummary } from '../../api/generated/model';
import { ButtonRouterLink } from '../../components/Button/Button';
import { RecordStub, RecordStubSkeleton } from '../../components/RecordStub/RecordStub';
import { Skeleton } from '../../components/Skeleton/Skeleton';
import { formatCount } from '../../lib/format';
import { groupByMonth, PAGE_SIZE, SORT_OPTIONS, type PageState } from './listState';
import { Pagination } from './Pagination';
import styles from './RecordList.module.css';

/*
 * 기록 목록 화면 둘(감상평 /records, 마이페이지의 내 기록 /my-page/records)이 함께 쓰는 부품. 주소와 문구만 화면이 정한다.
 */

interface RecordListProps {
  /** 결과 영역의 이름 */
  label: string;
  /** 아직 받지 못했으면 undefined */
  data: RecordPage | undefined;
  state: PageState;
  showAuthor: boolean;
  /** 상세로 넘길 history state(돌아올 목록) */
  linkState: unknown;
  /** 같은 조건의 다른 페이지 주소 */
  hrefFor: (page: number) => string;
  /** 기록이 하나도 없을 때 */
  empty: ReactNode;
}

export function RecordList({ label, data, state, linkState, showAuthor, hrefFor, empty }: RecordListProps) {
  const resultsRef = useFocusOnPageChange(state.page);
  return (
    <>
      {/* 항상 있는 라이브 영역. 페이지·조건을 바꾸면 불러오는 중과 끝난 것을 읽어 준다. */}
      <p role="status" className="visually-hidden">
        {data ? `감상평 ${String(state.page + 1)}페이지를 불러왔어요` : '감상평을 불러오는 중이에요'}
      </p>
      <section ref={resultsRef} className={styles.results} tabIndex={-1} aria-label={label} aria-busy={!data || undefined}>
        {data ? (
          <Results data={data} state={state} showAuthor={showAuthor} linkState={linkState} hrefFor={hrefFor} empty={empty} />
        ) : (
          <ListSkeleton grouped={state.sort === 'latest'} />
        )}
      </section>
    </>
  );
}

/** 페이지를 넘기면 누른 링크가 사라지므로 포커스를 결과 영역의 처음으로 옮긴다. 처음 열 때는 옮기지 않는다. */
function useFocusOnPageChange(page: number) {
  const ref = useRef<HTMLElement>(null);
  const previous = useRef(page);
  useEffect(() => {
    if (previous.current === page) return;
    previous.current = page;
    ref.current?.focus({ preventScroll: true });
  }, [page]);
  return ref;
}

type ResultsProps = Omit<RecordListProps, 'label' | 'data'> & { data: RecordPage };

function Results({ data, state, showAuthor, linkState, hrefFor, empty }: ResultsProps) {
  if (data.totalElements === 0) return empty;
  if (data.content.length === 0) return <PastLastPage totalPages={data.totalPages} hrefFor={hrefFor} />;

  const stubs = (records: readonly RecordSummary[]) => (
    <ul className={styles.stubs}>
      {records.map((record) => (
        <li key={record.id}>
          <RecordStub record={record} showAuthor={showAuthor} linkState={linkState} />
        </li>
      ))}
    </ul>
  );

  return (
    <>
      {state.sort === 'latest'
        ? groupByMonth(data.content).map((group) => (
            <section key={group.key} className={styles.month} aria-labelledby={`month-${group.key}`}>
              <h2 id={`month-${group.key}`} className={styles.monthTitle}>
                {group.label}
              </h2>
              {stubs(group.records)}
            </section>
          ))
        : stubs(data.content)}
      <Pagination page={state.page} totalPages={data.totalPages} hrefFor={hrefFor} />
    </>
  );
}

/** 기록이 없을 때의 안내. 다음에 할 일(링크)은 화면이 정한다. */
export function EmptyRecords({ title, children }: { title: string; children: ReactNode }) {
  return (
    <div className={styles.empty}>
      <h2 className={styles.emptyTitle}>{title}</h2>
      <p>방금 본 영화의 첫 한 줄을 남겨보세요.</p>
      <div className={styles.emptyActions}>{children}</div>
    </div>
  );
}

/** 마지막 페이지를 넘는 주소(오래된 링크, 그사이 지워진 기록). */
function PastLastPage({ totalPages, hrefFor }: { totalPages: number; hrefFor: (page: number) => string }) {
  return (
    <div className={styles.empty}>
      <h2 className={styles.emptyTitle}>이 페이지에는 감상평이 없어요</h2>
      <p>감상평은 {formatCount(totalPages)}페이지까지 있어요.</p>
      <div className={styles.emptyActions}>
        <ButtonRouterLink to={hrefFor(totalPages - 1)}>마지막 페이지로</ButtonRouterLink>
        <ButtonRouterLink to={hrefFor(0)}>첫 페이지로</ButtonRouterLink>
      </div>
    </div>
  );
}

/** 스텁과 같은 높이·배치의 자리 예약. 첫 화면에 보이는 것보다 많이 둬서 푸터가 튀지 않게 한 페이지만큼 그린다. */
function ListSkeleton({ grouped }: { grouped: boolean }) {
  const stubs = (
    <div className={styles.stubs}>
      {Array.from({ length: PAGE_SIZE }, (_, index) => (
        <RecordStubSkeleton key={index} />
      ))}
    </div>
  );
  if (!grouped) return stubs;
  return (
    <div className={styles.month}>
      <div className={styles.monthTitle}>
        <Skeleton shape="text" style={{ width: '6rem' }} />
      </div>
      {stubs}
    </div>
  );
}

/** 목록 조건을 고르는 링크 묶음. */
export function SegmentNav({ label, children }: { label: string; children: ReactNode }) {
  return (
    <nav aria-label={label}>
      <ul className={styles.segments}>{children}</ul>
    </nav>
  );
}

export function SegmentLink({ to, current, children }: { to: string; current: boolean; children: string }) {
  return (
    <Link className={styles.segment} to={to} aria-current={current ? 'true' : undefined}>
      {children}
    </Link>
  );
}

/** 정렬. 주소가 있는 링크이고, 바꾸면 첫 페이지로 간다. */
export function SortLinks({ sort, hrefFor }: { sort: ListRecordsSort; hrefFor: (sort: ListRecordsSort) => string }) {
  return (
    <SegmentNav label="정렬">
      {SORT_OPTIONS.map(({ value, label }) => (
        <li key={value}>
          <SegmentLink to={hrefFor(value)} current={sort === value}>
            {label}
          </SegmentLink>
        </li>
      ))}
    </SegmentNav>
  );
}
