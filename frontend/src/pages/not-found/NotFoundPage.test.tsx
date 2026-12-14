import { screen, waitFor } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { clickAndCheckPrevented } from '../../test/clickLink';
import { mockAuthApi } from '../../test/mockApi';
import { renderRoute } from '../../test/renderRoute';

describe('NotFoundPage', () => {
  it('없는 경로는 404 화면을 그리고 noindex 를 단다', () => {
    mockAuthApi();
    renderRoute('/no-such-page');
    expect(screen.getByRole('heading', { level: 1, name: '페이지를 찾을 수 없어요' })).toBeTruthy();
    expect(document.title).toBe('페이지를 찾을 수 없어요 — 무라벨');
    expect(document.querySelector('meta[name="robots"]')?.getAttribute('content')).toBe('noindex');
  });

  it('홈으로 가기는 라우터로 홈에 간다(페이지를 다시 받지 않는다)', async () => {
    mockAuthApi();
    const { router } = renderRoute('/no-such-page');
    const home = screen.getByRole('link', { name: '홈으로 가기' });
    expect(home.getAttribute('href')).toBe('/');
    expect(clickAndCheckPrevented(home)).toBe(true);
    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/');
    });
  });
});
