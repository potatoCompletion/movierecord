import { createBrowserRouter, type RouteObject } from 'react-router';
import { LoginPage } from '../pages/auth/LoginPage';
import { HomePage } from '../pages/home/HomePage';
import { MoviePage } from '../pages/content/MoviePage';
import { TvPage } from '../pages/content/TvPage';
import { SignupPage } from '../pages/auth/SignupPage';
import { NotFoundPage } from '../pages/not-found/NotFoundPage';
import { PersonPage } from '../pages/person/PersonPage';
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
      // nginx 는 이 두 경로만 정확히 SPA 로 보낸다(location = /auth/login 등). 그 밖의 /auth/* 는 Spring 이다.
      { path: 'auth/login', element: <LoginPage /> },
      { path: 'auth/signup', element: <SignupPage /> },
      { path: '*', element: <NotFoundPage /> },
    ],
  },
];

export function createRouter() {
  return createBrowserRouter(routes);
}
