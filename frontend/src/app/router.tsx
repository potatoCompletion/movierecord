import { createBrowserRouter, type RouteObject } from 'react-router';
import { LoginPage } from '../pages/auth/LoginPage';
import { SignupPage } from '../pages/auth/SignupPage';
import { NotFoundPage } from '../pages/not-found/NotFoundPage';
import { PersonPage } from '../pages/person/PersonPage';
import { RouteErrorPage } from '../pages/route-error/RouteErrorPage';
import { AppShell } from './AppShell';

export const routes: RouteObject[] = [
  {
    element: <AppShell />,
    errorElement: <RouteErrorPage />,
    children: [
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
