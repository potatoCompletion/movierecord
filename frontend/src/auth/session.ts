import { useQuery, type QueryClient } from '@tanstack/react-query';
import { getCurrentUser, getGetCurrentUserQueryKey } from '../api/generated/auth/auth';
import type { CurrentUser } from '../api/generated/model';
import { isApiError, onSessionExpired } from '../api/http';

/** GET /api/me 의 쿼리 키. 비로그인이면 데이터가 null 이다. */
export const currentUserQueryKey = getGetCurrentUserQueryKey();

/** 로그인 상태가 바뀌었는지 가끔 다시 본다(포커스 시). 그 사이에는 캐시를 쓴다. */
const CURRENT_USER_STALE_MS = 60 * 1000;

/**
 * 현재 사용자. 401 은 오류가 아니라 비로그인(null)이다.
 * customFetch 가 401 이면 토큰 재발급을 한 번 시도하고, 그래도 401 일 때만 여기까지 온다.
 */
export async function fetchCurrentUser(signal?: AbortSignal): Promise<CurrentUser | null> {
  try {
    return await getCurrentUser({ signal });
  } catch (error) {
    if (isApiError(error) && error.status === 401) return null;
    throw error;
  }
}

/**
 * 비로그인이 확정되면(null) 포커스 때 다시 확인하지 않는다. 비로그인 확인은 매번 토큰 재발급 요청(401)까지 가므로
 * nginx 의 재발급 레이트리밋을 쓰지 않게 줄인다. 다른 탭에서 로그인했으면 이 탭은 다음 페이지 이동 때 반영된다.
 * 로그인 상태이거나 확인이 실패했으면(5xx 등) 포커스 때 다시 확인한다.
 */
export function useCurrentUser() {
  return useQuery({
    queryKey: currentUserQueryKey,
    queryFn: ({ signal }) => fetchCurrentUser(signal),
    staleTime: CURRENT_USER_STALE_MS,
    refetchOnWindowFocus: (query) => query.state.data !== null,
  });
}

/** 토큰 재발급이 401 로 끝나면(다른 API 호출 중이라도) 캐시의 사용자를 비로그인으로 바꾼다. 등록 해제 함수를 돌려준다. */
export function bindSessionToQueryClient(queryClient: QueryClient): () => void {
  return onSessionExpired(() => {
    queryClient.setQueryData<CurrentUser | null>(currentUserQueryKey, null);
  });
}
