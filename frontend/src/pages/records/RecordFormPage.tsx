import { useState, type ReactNode } from 'react';
import { Navigate, useLocation, useParams, useSearchParams } from 'react-router';
import type { CurrentUser, RecordResponse } from '../../api/generated/model';
import { problemCode } from '../../api/http';
import { useCurrentUser } from '../../auth/session';
import { Button, ButtonRouterLink } from '../../components/Button/Button';
import { ErrorState } from '../../components/ErrorState/ErrorState';
import { Skeleton } from '../../components/Skeleton/Skeleton';
import { loginHrefReturningTo, recordHref } from '../../lib/contentLinks';
import { parseRecordId } from '../../lib/format';
import { newRecordValues, valuesFromRecord } from './form/formValues';
import { RecordEditor } from './form/RecordEditor';
import formStyles from './form/RecordForm.module.css';
import { listHrefFrom, withoutNotice } from './historyState';
import { RecordNotFound, RecordsLoadError } from './RecordErrors';
import { useRecordToEdit } from './recordQueries';

/** 감상평 작성(`/records/new`). 쿼리(tmdbId, mediaType, title, posterPath)로 작품을 미리 고를 수 있다. */
export function NewRecordPage() {
  const [params] = useSearchParams();
  return (
    <AuthorOnly>
      {(author, expired) => (
        <RecordEditor
          key={`${String(author.id)}?${params.toString()}`}
          authorId={author.id}
          expired={expired}
          record={null}
          baseline={newRecordValues(params)}
        />
      )}
    </AuthorOnly>
  );
}

/** 감상평 수정(`/records/:recordId/edit`). */
export function EditRecordPage() {
  const recordId = parseRecordId(useParams().recordId);
  const listHref = listHrefFrom(useLocation().state);
  if (recordId === null) return <RecordNotFound listHref={listHref} />;
  return (
    <AuthorOnly>
      {(author, expired) => (
        <EditRecord
          key={`${String(author.id)}:${String(recordId)}`}
          authorId={author.id}
          expired={expired}
          recordId={recordId}
          listHref={listHref}
        />
      )}
    </AuthorOnly>
  );
}

/**
 * 로그인한 사용자에게만 폼을 연다. 확인이 끝나기 전에는 자리만 보이고, 확인에 실패하면(네트워크·5xx) 로그인 화면으로 보내지 않고
 * 다시 시도하게 한다. 폼을 연 뒤에 로그인이 만료되면 화면을 옮기지 않고 expired 로 알린다(쓰던 내용을 잃지 않게).
 */
function AuthorOnly({ children }: { children: (author: CurrentUser, expired: boolean) => ReactNode }) {
  const location = useLocation();
  const { data: user, isError, isFetching, refetch } = useCurrentUser();
  const [author, setAuthor] = useState<CurrentUser | null>(null);
  if (user && user.id !== author?.id) setAuthor(user);

  if (author) return children(author, user === null);
  if (user === null) return <Navigate to={loginHrefReturningTo(location.pathname + location.search)} replace />;
  if (user === undefined && isError) {
    return (
      <>
        <title>로그인 상태를 확인하지 못했어요 — 무라벨</title>
        <ErrorState
          title="로그인 상태를 확인하지 못했어요"
          description="네트워크에 연결되어 있는지 확인한 뒤 다시 시도해 주세요."
          actions={
            <Button
              variant="primary"
              loading={isFetching}
              onClick={() => {
                void refetch();
              }}
            >
              다시 시도
            </Button>
          }
        />
      </>
    );
  }
  return <FormSkeleton />;
}

interface EditRecordProps {
  authorId: number;
  expired: boolean;
  recordId: number;
  listHref: string;
}

function EditRecord({ authorId, expired, recordId, listHref }: EditRecordProps) {
  const location = useLocation();
  const query = useRecordToEdit(recordId, authorId);
  // 폼을 연 뒤의 재조회(로그인 만료로 editable 이 바뀐 응답 등)가 쓰던 폼을 닫지 않게, 처음 받은 기록으로 고정한다.
  const [opened, setOpened] = useState<RecordResponse | null>(null);
  const fresh = query.isFetchedAfterMount && !query.isError ? query.data : undefined;
  if (!opened && fresh?.editable) setOpened(fresh);

  if (opened) return <RecordEditor authorId={authorId} expired={expired} record={opened} baseline={valuesFromRecord(opened)} />;
  if (query.isError) {
    if (problemCode(query.error) === 'RECORD_NOT_FOUND') return <RecordNotFound listHref={listHref} />;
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
  if (!fresh) return <FormSkeleton />;
  // 기록을 받는 사이 로그인이 만료된 것이면 권한이 없는 것이 아니다.
  if (expired) return <Navigate to={loginHrefReturningTo(location.pathname + location.search)} replace />;
  return (
    <>
      <title>수정할 수 없는 감상평이에요 — 무라벨</title>
      <ErrorState
        title="수정할 수 없는 감상평이에요"
        description="작성자나 관리자만 수정할 수 있어요."
        actions={
          <ButtonRouterLink to={recordHref(recordId)} state={withoutNotice(location.state)}>
            감상평 보기
          </ButtonRouterLink>
        }
      />
    </>
  );
}

function FormSkeleton() {
  return (
    <div className={formStyles.page} aria-busy="true">
      <title>불러오는 중 — 무라벨</title>
      <p role="status" className="visually-hidden">
        감상평 작성 화면을 불러오는 중이에요
      </p>
      <div className={formStyles.skeleton}>
        <Skeleton shape="text" style={{ width: '9rem', height: '2rem' }} />
        <Skeleton style={{ height: '52px' }} />
        <Skeleton style={{ width: '15rem', height: '48px' }} />
        <Skeleton style={{ height: '44px' }} />
      </div>
    </div>
  );
}
