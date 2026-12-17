import { useQuery, useQueryClient, type QueryClient } from '@tanstack/react-query';
import { getGetMovieQueryKey, getGetTvQueryKey } from '../../api/generated/content/content';
import { getGetHomeRecentRecordsQueryKey, getGetHomeTopRatingsQueryKey } from '../../api/generated/home/home';
import type { RecordResponse } from '../../api/generated/model';
import { getGetMyStatsQueryKey } from '../../api/generated/my-page/my-page';
import {
  getGetRecordQueryKey,
  getListRecordsQueryKey,
  getRecord,
  listRecords,
} from '../../api/generated/records/records';
import { confirmSession, type Session } from '../../auth/session';
import { PAGE_SIZE, type ListState } from './listState';

/*
 * 기록 응답의 editable 은 요청한 사용자에 따라 다르고, 액세스 토큰이 만료된 채 부르면 401 이 아니라 editable=false 인 200 이 온다.
 * 그래서 두 조회 모두
 * 1) 로그인 상태 확인이 끝난 뒤에만 시작하고(session.settled),
 * 2) 요청 직전에도 로그인 상태를 다시 확인하며(confirmSession, 필요하면 토큰 재발급),
 * 3) 쿼리 키에 누구의 응답인지를 넣어 로그인 상태가 바뀌면 이전 응답을 쓰지 않는다(session.key).
 */

export function useRecordList({ page, sort, filter }: ListState, session: Session) {
  const queryClient = useQueryClient();
  const params = { page, size: PAGE_SIZE, sort, filter };
  return useQuery({
    queryKey: [...getListRecordsQueryKey(params), { viewer: session.key }],
    queryFn: async ({ signal }) => {
      await confirmSession(queryClient);
      return listRecords(params, { signal });
    },
    enabled: session.settled && !(filter === 'mine' && session.user === null),
  });
}

function recordQueryKey(recordId: number, viewer: Session['key']) {
  return [...getGetRecordQueryKey(recordId), { viewer }];
}

export function useRecord(recordId: number, session: Session) {
  const queryClient = useQueryClient();
  return useQuery({
    queryKey: recordQueryKey(recordId, session.key),
    queryFn: async ({ signal }) => {
      await confirmSession(queryClient);
      return getRecord(recordId, { signal });
    },
    enabled: session.settled,
  });
}

/**
 * 수정할 기록. 수정은 전체 교체라 오래된 값으로 폼을 채우면 다른 곳에서 고친 내용을 되돌린다. 그래서 캐시가 있어도 다시 받고,
 * 호출하는 쪽은 isFetchedAfterMount 를 기다린다. 로그인이 만료돼도 열어 둔 폼이 바뀌지 않게 viewer 는 폼을 연 사용자로 고정한다.
 */
export function useRecordToEdit(recordId: number, viewerId: number) {
  const queryClient = useQueryClient();
  return useQuery({
    queryKey: recordQueryKey(recordId, viewerId),
    queryFn: async ({ signal }) => {
      await confirmSession(queryClient);
      return getRecord(recordId, { signal });
    },
    refetchOnMount: 'always',
  });
}

/**
 * 기록이 생기거나 바뀌거나 사라진 뒤 그 기록을 보이거나 세던 다른 화면의 캐시를 낡은 것으로 표시한다(다음에 열 때 다시 받는다).
 * contents 는 그 기록이 연결된 작품이다. 수정으로 작품이 바뀌면 이전 작품과 새 작품을 모두 준다.
 */
export function invalidateRecordViews(queryClient: QueryClient, contents: readonly RecordResponse['content'][]): void {
  const keys: (readonly unknown[])[] = [
    getListRecordsQueryKey(),
    getGetHomeRecentRecordsQueryKey(),
    getGetHomeTopRatingsQueryKey(),
    getGetMyStatsQueryKey(),
    ...contents.flatMap((content) =>
      content ? [content.mediaType === 'movie' ? getGetMovieQueryKey(content.tmdbId) : getGetTvQueryKey(content.tmdbId)] : [],
    ),
  ];
  for (const queryKey of keys) void queryClient.invalidateQueries({ queryKey });
}

/** 작성자 닉네임이 실리는 응답: 기록 목록·상세, 홈의 최근 감상평, 영화·TV 상세의 감상평(평점·예매 링크는 아니다). */
const AUTHOR_NAME_PATHS = /^\/api\/(?:records(?:\/\d+)?|home\/recent-records|(?:movies|tv)\/\d+)$/;

/** 닉네임을 바꾼 뒤 예전 닉네임이 실린 응답을 낡은 것으로 표시한다. 어느 화면에 실렸는지 모르므로 모두 표시한다. */
export function invalidateAuthorNames(queryClient: QueryClient): void {
  void queryClient.invalidateQueries({
    predicate: ({ queryKey: [path] }) => typeof path === 'string' && AUTHOR_NAME_PATHS.test(path),
  });
}

/** 저장한 뒤의 캐시. 상세는 저장 응답으로 바로 채워, 저장한 사용자가 상세에서 다시 기다리지 않게 한다. */
export function cacheSavedRecord(queryClient: QueryClient, saved: RecordResponse, previous: RecordResponse | null, viewerId: number): void {
  invalidateRecordViews(queryClient, [saved.content, previous?.content ?? null]);
  // 다른 로그인 상태로 받아 둔 상세도 낡은 것으로 표시한다. 떠나는 중인 수정 화면이 다시 받지는 않게 한다.
  void queryClient.invalidateQueries({ queryKey: getGetRecordQueryKey(saved.id), refetchType: 'none' });
  queryClient.setQueryData(recordQueryKey(saved.id, viewerId), saved);
}
