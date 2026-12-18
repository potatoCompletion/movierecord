import { createBrowserRouter, type RouteObject } from 'react-router';
import { AdminMembersPage } from '../pages/admin/AdminMembersPage';
import { LoginPage } from '../pages/auth/LoginPage';
import { HomePage } from '../pages/home/HomePage';
import { MoviePage } from '../pages/content/MoviePage';
import { TvPage } from '../pages/content/TvPage';
import { SignupPage } from '../pages/auth/SignupPage';
import { MyPageLayout } from '../pages/my-page/MyPageLayout';
import { MyRecordsPage } from '../pages/my-page/MyRecordsPage';
import { ProfilePage } from '../pages/my-page/ProfilePage';
import { StatsPage } from '../pages/my-page/StatsPage';
import { NotFoundPage } from '../pages/not-found/NotFoundPage';
import { PersonPage } from '../pages/person/PersonPage';
import { EditRecordPage, NewRecordPage } from '../pages/records/RecordFormPage';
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
      // nginx 는 이 네 경로의 GET·HEAD 만 SPA 로 보낸다({id} 는 숫자). 그 밖의 메서드(예전 서버 렌더링 폼의 POST 등)는 nginx 가 405 로 끝낸다.
      { path: 'records', element: <RecordsPage /> },
      { path: 'records/new', element: <NewRecordPage /> },
      { path: 'records/:recordId', element: <RecordPage /> },
      { path: 'records/:recordId/edit', element: <EditRecordPage /> },
      // nginx 는 정확히 이 세 경로의 GET 만 SPA 로 보낸다. POST /my-page/profile 과 그 밖의 하위 경로는 Spring 이다.
      {
        path: 'my-page',
        element: <MyPageLayout />,
        children: [
          { index: true, element: <StatsPage /> },
          { path: 'records', element: <MyRecordsPage /> },
          { path: 'profile', element: <ProfilePage /> },
        ],
      },
      // nginx 는 정확히 이 경로의 GET 만 SPA 로 보낸다. 배포 전에 연 화면의 승인·탈퇴·복구(POST)와 그 밖의 /admin/* 는 Spring 이다.
      { path: 'admin/members', element: <AdminMembersPage /> },
      // nginx 는 이 두 경로만 정확히 SPA 로 보낸다(location = /auth/login 등). 그 밖의 /auth/* 는 Spring 이다.
      { path: 'auth/login', element: <LoginPage /> },
      { path: 'auth/signup', element: <SignupPage /> },
      { path: '*', element: <NotFoundPage /> },
    ],
  },
];

/**
 * 전체 페이지로 연 화면(주소 입력, 바깥에서 온 링크·리다이렉트)에도 고유한 history 키를 준다. 라우터는 키가 없으면 모두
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
