import type { QueryClient } from '@tanstack/react-query';
import type { CurrentUser } from '../api/generated/model';
import { ApiError } from '../api/http';
import { currentUserQueryKey, fetchCurrentUser } from './session';

/** 저장 요청을 보내기 전에 실패했다. 응답이 없는 오류와 달리 저장되지 않은 것이 확실하다. */
export class NotSentError extends Error {}

/**
 * 로그인이 만료된 채 열려 있던 폼을 다른 탭에서 로그인한 뒤 저장할 때, 폼을 연 사용자와 같은 사용자인지 먼저 확인한다. 확인하지
 * 않으면 그사이 로그인한 다른 사용자의 것으로 저장된다. 만료되지 않았으면 요청을 더하지 않는다.
 */
export async function confirmSameUser(queryClient: QueryClient, userId: number): Promise<void> {
  if (queryClient.getQueryData<CurrentUser | null>(currentUserQueryKey) !== null) return;
  let user: CurrentUser | null;
  try {
    user = await queryClient.query({
      queryKey: currentUserQueryKey,
      queryFn: ({ signal }) => fetchCurrentUser(signal),
      staleTime: 0,
    });
  } catch (cause) {
    throw new NotSentError('로그인 상태를 확인하지 못했습니다', { cause });
  }
  if (user?.id !== userId) throw new ApiError(401, undefined);
}
