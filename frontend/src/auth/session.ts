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

export interface Session {
  /** 첫 확인이 끝났는지(성공·비로그인·실패 모두). 실패한 뒤 다시 확인하는 동안에도 true 다. */
  settled: boolean;
  /** 로그인한 사용자. 비로그인은 null, 아직 모르거나 확인에 실패했으면 undefined. */
  user: CurrentUser | null | undefined;
  /** 요청한 사용자에 따라 달라지는 응답을 나누는 쿼리 키 조각. */
  key: number | 'anonymous' | 'unknown';
}

/** 요청한 사용자에 따라 응답이 달라지는 공개 API(감상 기록)를 부르는 화면이 쓴다. */
export function useSession(): Session {
  const { data: user, isFetched } = useCurrentUser();
  return { settled: isFetched, user, key: user ? user.id : user === null ? 'anonymous' : 'unknown' };
}

/** 이보다 최근에 확인한 로그인 상태는 다시 확인하지 않는다(화면을 열 때 /api/me 를 두 번 부르지 않게). */
const SESSION_CONFIRMED_MS = 5 * 1000;

/**
 * 공개 API 를 로그인한 사용자로 부르기 직전의 확인. 액세스 토큰(15분)이 만료된 채 부르면 401 없이 비로그인 응답이 오므로,
 * 인증이 필요한 GET /api/me 를 먼저 불러 만료됐으면 토큰을 재발급받게 한다(customFetch).
 *
 * 비로그인이 확정됐거나 확인이 실패한 상태면 다시 부르지 않는다. 이번 확인이 실패해도 던지지 않는다(공개 조회는 계속한다).
 */
export async function confirmSession(queryClient: QueryClient): Promise<void> {
  if (!queryClient.getQueryData<CurrentUser | null>(currentUserQueryKey)) return;
  try {
    await queryClient.query({
      queryKey: currentUserQueryKey,
      queryFn: ({ signal }) => fetchCurrentUser(signal),
      staleTime: SESSION_CONFIRMED_MS,
    });
  } catch {
    // 로그인 상태를 확인하지 못했다. 헤더와 다음 포커스 때의 확인에 맡기고 공개 조회는 그대로 진행한다.
  }
}

/** 토큰 재발급이 401 로 끝나면(다른 API 호출 중이라도) 캐시의 사용자를 비로그인으로 바꾼다. 등록 해제 함수를 돌려준다. */
export function bindSessionToQueryClient(queryClient: QueryClient): () => void {
  return onSessionExpired(() => {
    queryClient.setQueryData<CurrentUser | null>(currentUserQueryKey, null);
  });
}
