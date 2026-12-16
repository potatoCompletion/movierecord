import { createBrowserRouter, type RouteObject } from 'react-router';
import { LoginPage } from '../pages/auth/LoginPage';
import { HomePage } from '../pages/home/HomePage';
import { MoviePage } from '../pages/content/MoviePage';
import { TvPage } from '../pages/content/TvPage';
import { SignupPage } from '../pages/auth/SignupPage';
import { NotFoundPage } from '../pages/not-found/NotFoundPage';
import { PersonPage } from '../pages/person/PersonPage';
import { RecordPage } from '../pages/records/RecordPage';
import { RecordsPage } from '../pages/records/RecordsPage';
import { RouteErrorPage } from '../pages/route-error/RouteErrorPage';
import { SearchPage } from '../pages/search/SearchPage';
import { AppShell } from './AppShell';

export const routes: RouteObject[] = [
  {
    element: <AppShell />,
    errorElement: <RouteErrorPage />,
    children: [
      // nginx 가 정확히 / 와 /search, /person/, /movie/, /tv/ 접두사를 SPA 로 보낸다(nginx/default.conf).
      { index: true, element: <HomePage /> },
      { path: 'search', element: <SearchPage /> },
      { path: 'movie/:movieId', element: <MoviePage /> },
      { path: 'tv/:tvId', element: <TvPage /> },
      { path: 'person/:personId', element: <PersonPage /> },
      // nginx 는 /records 와 /records/{숫자} 의 GET 만 SPA 로 보낸다. /records/new 와 /records/{id}/edit 은 아직 Spring 이다.
      { path: 'records', element: <RecordsPage /> },
      { path: 'records/:recordId', element: <RecordPage /> },
      // nginx 는 이 두 경로만 정확히 SPA 로 보낸다(location = /auth/login 등). 그 밖의 /auth/* 는 Spring 이다.
      { path: 'auth/login', element: <LoginPage /> },
      { path: 'auth/signup', element: <SignupPage /> },
      { path: '*', element: <NotFoundPage /> },
    ],
  },
];

/**
 * 전체 페이지로 연 화면(주소 입력, 서버 렌더링 화면에서 온 링크·리다이렉트)에도 고유한 history 키를 준다. 라우터는 키가 없으면 모두
 * 'default' 로 봐서, 한 탭에서 그렇게 연 화면끼리 스크롤 위치(ScrollRestoration)를 물려받는다. 새로고침이나 뒤로 가기로 다시 연
 * 화면은 이미 키가 있으므로 그대로 둬 보던 위치로 돌아간다.
 */
export function ensureHistoryKey(history: History = window.history): void {
  if (history.state !== null) return;
  history.replaceState({ key: Math.random().toString(36).slice(2, 10) }, '');
}

export function createRouter() {
  ensureHistoryKey();
  return createBrowserRouter(routes);
}
