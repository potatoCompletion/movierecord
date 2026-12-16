// 전역 CSS 를 가장 먼저 불러온다. 빌드 결과에서 @layer 순서 선언이 컴포넌트 CSS 보다 앞에 와야
// components 레이어가 reset·base 보다 우선한다(레이어 순서는 처음 등장한 순서로 정해진다).
import './styles/index.css';
import { QueryClientProvider } from '@tanstack/react-query';
import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { RouterProvider } from 'react-router';
import { createQueryClient } from './app/queryClient';
import { bindSessionToQueryClient } from './auth/session';
import { createRouter } from './app/router';
import { purgeExpiredDrafts } from './lib/draftStorage';

const container = document.getElementById('root');
if (!container) throw new Error('#root 요소가 없습니다');

const queryClient = createQueryClient();
// 토큰 재발급이 401 로 끝나면 헤더 등이 보는 /api/me 캐시를 비로그인으로 바꾼다.
bindSessionToQueryClient(queryClient);
const router = createRouter();
purgeExpiredDrafts();

createRoot(container).render(
  <StrictMode>
    <QueryClientProvider client={queryClient}>
      <RouterProvider router={router} />
    </QueryClientProvider>
  </StrictMode>,
);
