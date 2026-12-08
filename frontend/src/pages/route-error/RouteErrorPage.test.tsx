import { render, screen } from '@testing-library/react';
import { createMemoryRouter, RouterProvider } from 'react-router';
import { describe, expect, it, vi } from 'vitest';
import { routes } from '../../app/router';
import { RouteErrorPage } from './RouteErrorPage';

function Broken(): never {
  throw new Error('렌더링 실패');
}

describe('RouteErrorPage', () => {
  it('루트 라우트가 errorElement 로 쓴다', () => {
    expect(routes[0]?.errorElement).toBeTruthy();
  });

  it('렌더링 중 예외가 나면 오류 화면과 새로고침 버튼을 보여 준다', () => {
    // 라우터와 이 화면이 남기는 오류 로그는 테스트 출력에서 숨긴다.
    vi.spyOn(console, 'error').mockImplementation(() => undefined);
    vi.spyOn(console, 'warn').mockImplementation(() => undefined);
    const router = createMemoryRouter([{ path: '/', element: <Broken />, errorElement: <RouteErrorPage /> }]);
    render(<RouterProvider router={router} />);

    expect(screen.getByRole('alert')).toBeTruthy();
    expect(screen.getByRole('heading', { level: 1, name: '화면을 표시하지 못했어요' })).toBeTruthy();
    expect(screen.getByRole('button', { name: '새로고침' })).toBeTruthy();
  });
});
