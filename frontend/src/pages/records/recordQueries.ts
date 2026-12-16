import { useQuery, useQueryClient, type QueryClient } from '@tanstack/react-query';
import { getGetMovieQueryKey, getGetTvQueryKey } from '../../api/generated/content/content';
import { getGetHomeRecentRecordsQueryKey, getGetHomeTopRatingsQueryKey } from '../../api/generated/home/home';
import type { RecordResponse } from '../../api/generated/model';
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

export function useRecord(recordId: number, session: Session) {
  const queryClient = useQueryClient();
  return useQuery({
    queryKey: [...getGetRecordQueryKey(recordId), { viewer: session.key }],
    queryFn: async ({ signal }) => {
      await confirmSession(queryClient);
      return getRecord(recordId, { signal });
    },
    enabled: session.settled,
  });
}

/** 기록이 사라진 뒤 그 기록을 보이던 다른 화면의 캐시를 낡은 것으로 표시한다(다음에 열 때 다시 받는다). */
export function invalidateAfterRemoval(queryClient: QueryClient, { content }: RecordResponse): void {
  const keys: (readonly unknown[])[] = [
    getListRecordsQueryKey(),
    getGetHomeRecentRecordsQueryKey(),
    getGetHomeTopRatingsQueryKey(),
  ];
  if (content) {
    keys.push(content.mediaType === 'movie' ? getGetMovieQueryKey(content.tmdbId) : getGetTvQueryKey(content.tmdbId));
  }
  for (const queryKey of keys) void queryClient.invalidateQueries({ queryKey });
}
