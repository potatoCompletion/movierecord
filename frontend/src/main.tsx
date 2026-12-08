// 전역 CSS 를 가장 먼저 불러온다. 빌드 결과에서 @layer 순서 선언이 컴포넌트 CSS 보다 앞에 와야
// components 레이어가 reset·base 보다 우선한다(레이어 순서는 처음 등장한 순서로 정해진다).
import './styles/index.css';
import { QueryClientProvider } from '@tanstack/react-query';
import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { RouterProvider } from 'react-router';
import { createQueryClient } from './app/queryClient';
import { createRouter } from './app/router';

const container = document.getElementById('root');
if (!container) throw new Error('#root 요소가 없습니다');

const queryClient = createQueryClient();
const router = createRouter();

createRoot(container).render(
  <StrictMode>
    <QueryClientProvider client={queryClient}>
      <RouterProvider router={router} />
    </QueryClientProvider>
  </StrictMode>,
);
