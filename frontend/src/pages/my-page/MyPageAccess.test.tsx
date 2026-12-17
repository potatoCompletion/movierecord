import { act, screen, waitFor, within } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { currentUserQueryKey } from '../../auth/session';
import { clickAndCheckPrevented } from '../../test/clickLink';
import { myStatsFixture, recordPage, recordSummary } from '../../test/fixtures';
import { jsonResponse, mockAuthApi, problemResponse, userFixture } from '../../test/mockApi';
import { renderRoute } from '../../test/renderRoute';

const PATHS = ['/my-page', '/my-page/records?page=1&sort=rating', '/my-page/profile?success'];

function mockMyPage(options: Parameters<typeof mockAuthApi>[0] = {}) {
  return mockAuthApi({
    user: userFixture,
    ...options,
    routes: {
      'GET /api/me/stats': () => jsonResponse(myStatsFixture),
      'GET /api/records': () => jsonResponse(recordPage([recordSummary({ id: 1, title: '소금꽃' })])),
      ...options.routes,
    },
  });
}

describe('마이페이지 로그인 확인', () => {
  it.each(PATHS)('비로그인으로 %s 를 열면 API 를 부르지 않고 지금 주소를 next 로 붙여 로그인 화면으로 보낸다', async (path) => {
    const api = mockMyPage({ user: null });
    const { router } = renderRoute(path);
    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/auth/login');
    });
    expect(new URLSearchParams(router.state.location.search).get('next')).toBe(path);
    expect(api.keys().filter((key) => key === 'GET /api/me/stats' || key === 'GET /api/records')).toEqual([]);
  });

  it.each(
    PATHS.flatMap((path) => [
      [path, '429', () => problemResponse(429, 'RATE_LIMITED')] as const,
      [path, '5xx', () => problemResponse(503, 'EXTERNAL_UNAVAILABLE')] as const,
      [path, '네트워크 오류', () => Promise.reject<Response>(new TypeError('Failed to fetch'))] as const,
    ]),
  )('%s: 로그인 확인이 %s 로 실패하면 보내지 않고 다시 시도하게 한다', async (path, _name, failure) => {
    let fail = true;
    mockMyPage({ routes: { 'GET /api/me': () => (fail ? failure() : jsonResponse(userFixture)) } });
    const { router } = renderRoute(path);
    expect(await screen.findByRole('heading', { name: '로그인 상태를 확인하지 못했어요' })).toBeTruthy();
    expect(router.state.location.pathname).toBe(path.replace(/\?.*/, ''));
    fail = false;
    act(() => {
      screen.getByRole('button', { name: '다시 시도' }).click();
    });
    await waitFor(() => {
      expect(screen.queryByRole('heading', { name: '로그인 상태를 확인하지 못했어요' })).toBeNull();
    });
    expect(await screen.findByRole('heading', { level: 1 })).toBeTruthy();
    expect(router.state.location.pathname).toBe(path.replace(/\?.*/, ''));
  });

  it.each(['/my-page', '/my-page/records'])('%s 를 보는 중 로그인이 만료되면 로그인 화면으로 보낸다', async (path) => {
    mockMyPage();
    const { router, queryClient } = renderRoute(path);
    await screen.findByRole('heading', { level: 1 });
    act(() => {
      queryClient.setQueryData(currentUserQueryKey, null);
    });
    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/auth/login');
    });
    expect(new URLSearchParams(router.state.location.search).get('next')).toBe(path);
  });
});

describe('마이페이지 이동', () => {
  it('주소가 있는 링크 셋이고 지금 화면만 aria-current="page" 다. 라우터로 이동하고 포커스를 잃지 않는다', async () => {
    mockMyPage();
    const { router } = renderRoute('/my-page/records?sort=title');
    const nav = screen.getByRole('navigation', { name: '마이페이지' });
    const links = within(nav).getAllByRole('link');
    expect(links.map((link) => [link.textContent, link.getAttribute('href'), link.getAttribute('aria-current')])).toEqual([
      ['통계', '/my-page', null],
      ['내 기록', '/my-page/records', 'page'],
      ['내 정보 수정', '/my-page/profile', null],
    ]);
    expect(screen.queryByRole('tablist')).toBeNull();

    const stats = within(nav).getByRole('link', { name: '통계' });
    stats.focus();
    expect(clickAndCheckPrevented(stats)).toBe(true);
    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/my-page');
    });
    expect(stats.getAttribute('aria-current')).toBe('page');
    expect(document.activeElement).toBe(stats);
    // 관리자 링크와 로그아웃은 헤더에만 있다.
    expect(within(screen.getByRole('main')).queryByRole('button', { name: '로그아웃' })).toBeNull();
  });
});
