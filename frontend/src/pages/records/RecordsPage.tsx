import { Navigate, useLocation, useSearchParams } from 'react-router';
import { useSession } from '../../auth/session';
import { ButtonRouterLink } from '../../components/Button/Button';
import { Skeleton } from '../../components/Skeleton/Skeleton';
import { loginHrefReturningTo, NEW_RECORD_HREF } from '../../lib/contentLinks';
import { formatCount } from '../../lib/format';
import { detailStateFrom } from './historyState';
import { parseListState, recordsHref, type ListState } from './listState';
import { RecordsLoadError } from './RecordErrors';
import { EmptyRecords, RecordList, SegmentLink, SegmentNav, SortLinks } from './RecordList';
import { RecordNoticeMessage } from './RecordNoticeMessage';
import { useRecordList } from './recordQueries';
import styles from './RecordsPage.module.css';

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
      <RecordNoticeMessage />
      <header className={styles.header}>
        <div className={styles.heading}>
          <h1 className={styles.title}>감상평</h1>
          <p className={styles.count}>
            {query.data ? <CountText state={state} total={query.data.totalElements} /> : <Skeleton shape="text" style={{ width: '14rem' }} />}
          </p>
        </div>
        {loggedIn && (
          <ButtonRouterLink variant="primary" to={NEW_RECORD_HREF} state={detailStateFrom(location.search)}>
            감상평 등록
          </ButtonRouterLink>
        )}
      </header>
      <ListControls state={state} loggedIn={loggedIn} />
      <RecordList
        label="감상평 목록"
        data={query.data}
        state={state}
        showAuthor={state.filter === 'all'}
        linkState={detailStateFrom(location.search)}
        hrefFor={(page) => recordsHref({ ...state, page })}
        empty={<EmptyList state={state} loggedIn={loggedIn} />}
      />
    </div>
  );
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
      <SegmentNav label="보기">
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
      </SegmentNav>
      <SortLinks sort={state.sort} hrefFor={(sort) => recordsHref({ ...state, page: 0, sort })} />
    </div>
  );
}

function EmptyList({ state, loggedIn }: { state: ListState; loggedIn: boolean }) {
  const mine = state.filter === 'mine';
  return (
    <EmptyRecords title={mine ? '아직 내가 남긴 감상평이 없어요' : '아직 기록된 감상평이 없어요'}>
      {loggedIn && <ButtonRouterLink to={NEW_RECORD_HREF}>첫 감상평 등록하기</ButtonRouterLink>}
      {mine && <ButtonRouterLink to={recordsHref({ ...state, page: 0, filter: 'all' })}>전체 감상평 보기</ButtonRouterLink>}
    </EmptyRecords>
  );
}
