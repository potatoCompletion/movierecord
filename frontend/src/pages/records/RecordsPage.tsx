import { useEffect, useRef, useState } from 'react';
import { Link, Navigate, useLocation, useNavigate, useSearchParams } from 'react-router';
import type { RecordPage, RecordSummary } from '../../api/generated/model';
import { useSession } from '../../auth/session';
import { Announcer } from '../../components/Announcer/Announcer';
import { ButtonLink, ButtonRouterLink } from '../../components/Button/Button';
import { FormMessage } from '../../components/FormMessage/FormMessage';
import { RecordStub, RecordStubSkeleton } from '../../components/RecordStub/RecordStub';
import { Skeleton } from '../../components/Skeleton/Skeleton';
import { loginHrefReturningTo, NEW_RECORD_HREF } from '../../lib/contentLinks';
import { formatCount } from '../../lib/format';
import { detailStateFrom, noticeFrom, type RecordNotice } from './historyState';
import { groupByMonth, PAGE_SIZE, parseListState, recordsHref, SORT_OPTIONS, type ListState } from './listState';
import { Pagination } from './Pagination';
import { RecordsLoadError } from './RecordErrors';
import { useRecordList } from './recordQueries';
import styles from './RecordsPage.module.css';

export const NOTICE_MESSAGES: Readonly<Record<RecordNotice, string>> = {
  deleted: '감상평을 삭제했어요',
  alreadyDeleted: '이미 지워진 감상평이에요',
};

/**
 * 감상평 목록(`/records`). 조건(page·sort·filter)은 서버 렌더링 목록과 같은 이름으로 URL 에 둔다.
 * "내 감상평"은 로그인해야 하므로 비로그인이면 지금 주소를 next 로 붙여 로그인 화면으로 보낸다.
 */
export function RecordsPage() {
  const [params] = useSearchParams();
  const location = useLocation();
  const session = useSession();
  const state = parseListState(params);
  const query = useRecordList(state, session);
  const notice = useNoticeOnce();
  const resultsRef = useFocusOnPageChange(state.page);

  if (state.filter === 'mine' && session.user === null) {
    return <Navigate to={loginHrefReturningTo(location.pathname + location.search)} replace />;
  }
  if (query.isError) {
    return (
      <RecordsLoadError
        error={query.error}
        retrying={query.isFetching}
        onRetry={() => {
          void query.refetch();
        }}
      />
    );
  }

  const loggedIn = Boolean(session.user);
  return (
    <div className={styles.page}>
      <title>{`${state.filter === 'mine' ? '내 감상평' : '감상평'} — 무라벨`}</title>
      <Announcer message={notice && NOTICE_MESSAGES[notice]} />
      {notice && (
        <div className={styles.notice}>
          <FormMessage tone={notice === 'deleted' ? 'success' : 'info'}>{NOTICE_MESSAGES[notice]}</FormMessage>
        </div>
      )}
      <header className={styles.header}>
        <div className={styles.heading}>
          <h1 className={styles.title}>감상평</h1>
          <p className={styles.count}>
            {query.data ? <CountText state={state} total={query.data.totalElements} /> : <Skeleton shape="text" style={{ width: '14rem' }} />}
          </p>
        </div>
        {loggedIn && (
          <ButtonLink variant="primary" href={NEW_RECORD_HREF}>
            감상평 등록
          </ButtonLink>
        )}
      </header>
      <ListControls state={state} loggedIn={loggedIn} />
      {/* 항상 있는 라이브 영역. 페이지·조건을 바꾸면 불러오는 중과 끝난 것을 읽어 준다. */}
      <p role="status" className="visually-hidden">
        {query.isPending ? '감상평을 불러오는 중이에요' : `감상평 ${String(state.page + 1)}페이지를 불러왔어요`}
      </p>
      <section ref={resultsRef} className={styles.results} tabIndex={-1} aria-label="감상평 목록" aria-busy={query.isPending || undefined}>
        {query.isPending ? (
          <ListSkeleton grouped={state.sort === 'latest'} />
        ) : (
          <Results data={query.data} state={state} loggedIn={loggedIn} listSearch={location.search} />
        )}
      </section>
    </div>
  );
}

/**
 * 삭제 뒤 넘어온 안내를 한 번만 보인다. history state 는 새로고침해도 남으므로 읽은 뒤 바로 지운다.
 * 목록 조건을 바꾸면 안내를 거둔다.
 */
function useNoticeOnce(): RecordNotice | null {
  const location = useLocation();
  const navigate = useNavigate();
  const [received] = useState(() => ({ notice: noticeFrom(location.state), search: location.search }));
  const pending = noticeFrom(location.state) !== null;

  useEffect(() => {
    if (!pending) return;
    void navigate({ pathname: location.pathname, search: location.search }, { replace: true, state: null, preventScrollReset: true });
  }, [pending, navigate, location.pathname, location.search]);

  return received.search === location.search ? received.notice : null;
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

function CountText({ state, total }: { state: ListState; total: number }) {
  return state.filter === 'mine' ? (
    <>
      내가 남긴 감상평 <strong>{formatCount(total)}</strong>편
    </>
  ) : (
    <>
      <strong>{formatCount(total)}</strong>편의 감상평이 기록되어 있어요
    </>
  );
}

/** 보기(전체·내 감상평)와 정렬. 주소가 있는 링크이고, 바꾸면 첫 페이지로 간다. */
function ListControls({ state, loggedIn }: { state: ListState; loggedIn: boolean }) {
  return (
    <div className={styles.controls}>
      <nav aria-label="보기">
        <ul className={styles.segments}>
          <li>
            <SegmentLink to={recordsHref({ ...state, page: 0, filter: 'all' })} current={state.filter === 'all'}>
              전체
            </SegmentLink>
          </li>
          {loggedIn && (
            <li>
              <SegmentLink to={recordsHref({ ...state, page: 0, filter: 'mine' })} current={state.filter === 'mine'}>
                내 감상평
              </SegmentLink>
            </li>
          )}
        </ul>
      </nav>
      <nav aria-label="정렬">
        <ul className={styles.segments}>
          {SORT_OPTIONS.map(({ value, label }) => (
            <li key={value}>
              <SegmentLink to={recordsHref({ ...state, page: 0, sort: value })} current={state.sort === value}>
                {label}
              </SegmentLink>
            </li>
          ))}
        </ul>
      </nav>
    </div>
  );
}

function SegmentLink({ to, current, children }: { to: string; current: boolean; children: string }) {
  return (
    <Link className={styles.segment} to={to} aria-current={current ? 'true' : undefined}>
      {children}
    </Link>
  );
}

interface ResultsProps {
  data: RecordPage;
  state: ListState;
  loggedIn: boolean;
  listSearch: string;
}

function Results({ data, state, loggedIn, listSearch }: ResultsProps) {
  if (data.totalElements === 0) return <EmptyList state={state} loggedIn={loggedIn} />;
  if (data.content.length === 0) return <PastLastPage state={state} totalPages={data.totalPages} />;

  const stubs = (records: readonly RecordSummary[]) => (
    <ul className={styles.stubs}>
      {records.map((record) => (
        <li key={record.id}>
          <RecordStub record={record} showAuthor={state.filter === 'all'} linkState={detailStateFrom(listSearch)} />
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
      <Pagination page={state.page} totalPages={data.totalPages} hrefFor={(page) => recordsHref({ ...state, page })} />
    </>
  );
}

function EmptyList({ state, loggedIn }: { state: ListState; loggedIn: boolean }) {
  const mine = state.filter === 'mine';
  return (
    <div className={styles.empty}>
      <h2 className={styles.emptyTitle}>{mine ? '아직 내가 남긴 감상평이 없어요' : '아직 기록된 감상평이 없어요'}</h2>
      <p>방금 본 영화의 첫 한 줄을 남겨보세요.</p>
      <div className={styles.emptyActions}>
        {loggedIn && <ButtonLink href={NEW_RECORD_HREF}>첫 감상평 등록하기</ButtonLink>}
        {mine && <ButtonRouterLink to={recordsHref({ ...state, page: 0, filter: 'all' })}>전체 감상평 보기</ButtonRouterLink>}
      </div>
    </div>
  );
}

/** 마지막 페이지를 넘는 주소(오래된 링크, 그사이 지워진 기록). */
function PastLastPage({ state, totalPages }: { state: ListState; totalPages: number }) {
  return (
    <div className={styles.empty}>
      <h2 className={styles.emptyTitle}>이 페이지에는 감상평이 없어요</h2>
      <p>감상평은 {formatCount(totalPages)}페이지까지 있어요.</p>
      <div className={styles.emptyActions}>
        <ButtonRouterLink to={recordsHref({ ...state, page: totalPages - 1 })}>마지막 페이지로</ButtonRouterLink>
        <ButtonRouterLink to={recordsHref({ ...state, page: 0 })}>첫 페이지로</ButtonRouterLink>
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
