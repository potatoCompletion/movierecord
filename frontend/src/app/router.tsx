import { createBrowserRouter } from 'react-router';
import { NotFoundPage } from '../pages/not-found/NotFoundPage';
import { PersonPage } from '../pages/person/PersonPage';
import { AppShell } from './AppShell';

export const routes = [
  {
    element: <AppShell />,
    children: [
      { path: 'person/:personId', element: <PersonPage /> },
      { path: '*', element: <NotFoundPage /> },
    ],
  },
];

export function createRouter() {
  return createBrowserRouter(routes);
}
