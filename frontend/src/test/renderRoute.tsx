import { QueryClientProvider } from '@tanstack/react-query';
import { render } from '@testing-library/react';
import { createMemoryRouter, RouterProvider } from 'react-router';
import { createQueryClient } from '../app/queryClient';
import { routes } from '../app/router';
import { bindSessionToQueryClient } from '../auth/session';

/**
 * 실제 라우트 정의와 운영 QueryClient 설정(재시도 정책 포함)으로 한 경로를 렌더링한다.
 * 재시도 사이 대기만 0 으로 줄인다.
 */
export function renderRoute(path: string | { pathname: string; search?: string; state?: unknown }) {
  const queryClient = createQueryClient();
  const defaults = queryClient.getDefaultOptions();
  queryClient.setDefaultOptions({ ...defaults, queries: { ...defaults.queries, retryDelay: 0 } });
  bindSessionToQueryClient(queryClient);
  const router = createMemoryRouter(routes, { initialEntries: [path] });
  const view = render(
    <QueryClientProvider client={queryClient}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  );
  return { ...view, queryClient, router };
}
