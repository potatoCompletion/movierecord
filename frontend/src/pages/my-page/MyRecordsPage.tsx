import { useLocation, useSearchParams } from 'react-router';
import { RequireUser } from '../../auth/RequireUser';
import { useSession } from '../../auth/session';
import { ButtonRouterLink } from '../../components/Button/Button';
import { Skeleton } from '../../components/Skeleton/Skeleton';
import { NEW_RECORD_HREF } from '../../lib/contentLinks';
import { formatCount } from '../../lib/format';
import { detailStateFrom } from '../records/historyState';
import { myRecordsHref, parseListState, type ListState } from '../records/listState';
import { RecordsLoadError } from '../records/RecordErrors';
import { EmptyRecords, RecordList, SortLinks } from '../records/RecordList';
import { RecordNoticeMessage } from '../records/RecordNoticeMessage';
import { useRecordList } from '../records/recordQueries';
import styles from './MyPage.module.css';

/** 마이페이지의 내 기록(`/my-page/records`). 조건(page·sort)은 서버 렌더링 화면과 같은 이름으로 URL 에 둔다. */
export function MyRecordsPage() {
  const [params] = useSearchParams();
  const state: ListState = { ...parseListState(params), filter: 'mine' };
  return (
    <RequireUser pending={<MyRecordsFrame state={state} query={null} />}>{() => <MyRecords state={state} />}</RequireUser>
  );
}

function MyRecords({ state }: { state: ListState }) {
  return <MyRecordsFrame state={state} query={useRecordList(state, useSession())} />;
}

/** 로그인 확인 중(query 가 null)에도 같은 틀을 그려 화면이 튀지 않게 한다. */
function MyRecordsFrame({ state, query }: { state: ListState; query: ReturnType<typeof useRecordList> | null }) {
  const detailState = detailStateFrom(useLocation().search, 'myRecords');
  if (query?.isError) {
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
  return (
    <>
      <title>내 기록 — 무라벨</title>
      <RecordNoticeMessage />
      <header className={styles.header}>
        <div>
          <h1 className={styles.title}>내 기록</h1>
          <p className={styles.count}>
            {query?.data ? (
              <>
                내가 남긴 감상평 <strong>{formatCount(query.data.totalElements)}</strong>편
              </>
            ) : (
              <Skeleton shape="text" style={{ width: '11rem' }} />
            )}
          </p>
        </div>
        <ButtonRouterLink variant="primary" to={NEW_RECORD_HREF} state={detailState}>
          감상평 등록
        </ButtonRouterLink>
      </header>
      <div className={styles.sort}>
        <SortLinks sort={state.sort} hrefFor={(sort) => myRecordsHref({ page: 0, sort })} />
      </div>
      <RecordList
        label="내 기록 목록"
        data={query?.data}
        state={state}
        showAuthor={false}
        linkState={detailState}
        hrefFor={(page) => myRecordsHref({ ...state, page })}
        empty={
          <EmptyRecords title="아직 기록된 감상평이 없어요">
            <ButtonRouterLink to={NEW_RECORD_HREF} state={detailState}>
              첫 감상평 등록하기
            </ButtonRouterLink>
          </EmptyRecords>
        }
      />
    </>
  );
}
