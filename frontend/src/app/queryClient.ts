import { QueryClient } from '@tanstack/react-query';
import { isApiError } from '../api/http';

/**
 * 4xx 와 503 은 다시 보내도 결과가 같다(503 은 서킷이 열린 경우가 많다). 사용자가 직접 다시 시도하게 한다.
 * 502 중에서도 서버가 EXTERNAL_ERROR(외부 API 의 인증·권한 오류 등)라고 알려 주면 다시 보내도 같으므로 두지 않는다.
 * Problem 본문 없는 502(nginx 가 앱에 닿지 못한 경우 등)를 포함해 네트워크 오류와 그 밖의 5xx 만 한 번 자동으로 다시 시도한다.
 */
export function shouldRetry(failureCount: number, error: unknown): boolean {
  if (failureCount >= 1) return false;
  if (!isApiError(error)) return false;
  if (error.problem?.code === 'EXTERNAL_ERROR') return false;
  return error.status === 0 || (error.status >= 500 && error.status !== 503);
}

export function createQueryClient(): QueryClient {
  return new QueryClient({
    defaultOptions: {
      queries: {
        retry: shouldRetry,
        staleTime: 5 * 60 * 1000,
        refetchOnWindowFocus: false,
      },
    },
  });
}
