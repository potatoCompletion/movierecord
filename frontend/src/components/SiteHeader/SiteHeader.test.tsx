import { QueryClientProvider } from '@tanstack/react-query';
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { createMemoryRouter, RouterProvider } from 'react-router';
import { describe, expect, it, vi } from 'vitest';
import { createQueryClient } from '../../app/queryClient';
import { bindSessionToQueryClient, currentUserQueryKey } from '../../auth/session';
import { browserNavigation } from '../../lib/navigation';
import {
  adminFixture,
  jsonResponse,
  mockAuthApi,
  noContentResponse,
  problemResponse,
  userFixture,
} from '../../test/mockApi';
import { renderRoute } from '../../test/renderRoute';
import { SiteHeader } from './SiteHeader';

/** 헤더만 실제 QueryClient 설정과 라우터 안에서 그린다. */
function renderHeader(path = '/person/1') {
  const queryClient = createQueryClient();
  bindSessionToQueryClient(queryClient);
  const router = createMemoryRouter([{ path: '*', element: <SiteHeader /> }], { initialEntries: [path] });
  render(
    <QueryClientProvider client={queryClient}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  );
  return { header: screen.getByRole('banner'), queryClient };
}

function searchParts() {
  const form = screen.getByRole('search');
  if (!(form instanceof HTMLFormElement)) throw new Error('검색 영역이 form 이 아닙니다');
  const input = within(form).getByRole('searchbox', { name: '검색' });
  if (!(input instanceof HTMLInputElement)) throw new Error('검색 입력란이 input 이 아닙니다');
  return { form, input };
}

describe('SiteHeader 공통 구성', () => {
  it('로고는 서버 헤더와 같은 이미지이고 홈(/)으로 전체 페이지 이동하는 링크다', () => {
    mockAuthApi();
    const { header } = renderHeader();
    const home = within(header).getByRole('link', { name: 'Murabel' });
    expect(home.getAttribute('href')).toBe('/');
    const logo = within(home).getByRole('img', { name: 'Murabel' });
    expect(logo.getAttribute('src')).toBe('/images/murabel_logo.png');
    expect(logo.getAttribute('width')).toBe('100');
    expect(logo.getAttribute('height')).toBe('100');
  });

  it('서버 헤더와 같은 메뉴 링크를 같은 순서로 둔다', () => {
    mockAuthApi();
    renderHeader();
    const nav = screen.getByRole('navigation', { name: '사이트 탐색' });
    const links = within(nav).getAllByRole('link');
    expect(links.map((link) => [link.textContent, link.getAttribute('href')])).toEqual([
      ['홈', '/'],
      ['감상평', '/records'],
      ['마이페이지', '/my-page'],
    ]);
  });

  it('검색은 서버 검색 화면(GET /search?q=)으로 제출하는 폼이다', () => {
    mockAuthApi();
    renderHeader();
    const { form, input } = searchParts();
    expect(form.getAttribute('action')).toBe('/search');
    expect(form.getAttribute('method')).toBe('get');
    expect(input.name).toBe('q');
    expect(input.placeholder).toBe('영화, TV, 인물 검색...');
    expect(within(form).getByRole('button', { name: '검색' }).getAttribute('type')).toBe('submit');
  });

  it('검색어가 비어 있거나 공백뿐이면 제출하지 않고 입력란에 포커스를 둔다', () => {
    mockAuthApi();
    renderHeader();
    const { form, input } = searchParts();

    expect(fireEvent.submit(form)).toBe(false);

    fireEvent.change(input, { target: { value: '   ' } });
    expect(fireEvent.submit(form)).toBe(false);
    expect(document.activeElement).toBe(input);
  });

  it('검색어 앞뒤 공백을 지우고 제출한다', () => {
    mockAuthApi();
    renderHeader();
    const { form, input } = searchParts();

    fireEvent.change(input, { target: { value: '  기생충 ' } });
    expect(fireEvent.submit(form)).toBe(true);
    expect(input.value).toBe('기생충');
  });

  it('모든 라우트의 AppShell 에 들어간다', async () => {
    mockAuthApi();
    renderRoute('/no-such-page');
    const header = screen.getByRole('banner');
    expect(within(header).getByRole('search')).toBeTruthy();
    expect(await within(header).findByRole('link', { name: '로그인' })).toBeTruthy();
  });
});

describe('SiteHeader 로그인 상태', () => {
  it('비로그인이면 로그인 링크만 두고, 지금 화면을 next 로 넘긴다', async () => {
    const api = mockAuthApi();
    const { header } = renderHeader('/person/287?tab=films');

    const login = await within(header).findByRole('link', { name: '로그인' });
    expect(login.getAttribute('href')).toBe('/auth/login?next=%2Fperson%2F287%3Ftab%3Dfilms');
    expect(within(header).queryByRole('button', { name: '로그아웃' })).toBeNull();
    // GET /api/me 401 → 회전 1회(401) → 비로그인 확정. 더 부르지 않는다.
    expect(api.keys()).toEqual(['GET /api/me', 'GET /api/auth/csrf', 'POST /api/auth/refresh']);
  });

  it('로그인 화면에서는 로그인 링크를 두지 않는다', async () => {
    const api = mockAuthApi();
    const { header } = renderHeader('/auth/login');
    await waitFor(() => {
      expect(api.keys()).toContain('POST /api/auth/refresh');
    });
    expect(within(header).queryByRole('link', { name: '로그인' })).toBeNull();
  });

  it('로그인했으면 닉네임·마이페이지·로그아웃을 두고, 관리자 링크는 없다', async () => {
    mockAuthApi({ user: userFixture });
    const { header } = renderHeader();

    expect(await within(header).findByText('영사기사')).toBeTruthy();
    // 메뉴의 마이페이지와 계정 영역의 마이페이지(서버 헤더와 같다).
    const myPage = within(header).getAllByRole('link', { name: '마이페이지' });
    expect(myPage.map((link) => link.getAttribute('href'))).toEqual(['/my-page', '/my-page']);
    expect(within(header).getByRole('button', { name: '로그아웃' })).toBeTruthy();
    expect(within(header).queryByRole('link', { name: '관리자 페이지' })).toBeNull();
    expect(within(header).queryByRole('link', { name: '로그인' })).toBeNull();
  });

  it('ADMIN 이면 관리자 페이지 링크(서버 화면)를 둔다', async () => {
    mockAuthApi({ user: adminFixture });
    const { header } = renderHeader();
    const admin = await within(header).findByRole('link', { name: '관리자 페이지' });
    expect(admin.getAttribute('href')).toBe('/admin/members');
  });

  it('액세스 토큰이 만료됐어도 회전에 성공하면 로그인 상태로 보인다', async () => {
    let rotated = false;
    const api = mockAuthApi({
      routes: {
        'GET /api/me': () => (rotated ? jsonResponse(userFixture) : problemResponse(401, 'UNAUTHENTICATED')),
        'POST /api/auth/refresh': () => {
          rotated = true;
          return noContentResponse();
        },
      },
    });
    const { header } = renderHeader();
    expect(await within(header).findByText('영사기사')).toBeTruthy();
    expect(api.keys().filter((key) => key === 'POST /api/auth/refresh')).toHaveLength(1);
  });

  it('로그아웃이 성공하면 me 캐시를 비우고 홈으로 전체 페이지 이동한다', async () => {
    const assign = vi.spyOn(browserNavigation, 'assign').mockImplementation(() => undefined);
    const api = mockAuthApi({ user: userFixture, routes: { 'POST /api/auth/logout': () => noContentResponse() } });
    const { header, queryClient } = renderHeader();

    fireEvent.click(await within(header).findByRole('button', { name: '로그아웃' }));

    await waitFor(() => {
      expect(assign).toHaveBeenCalledWith('/');
    });
    expect(queryClient.getQueryData(currentUserQueryKey)).toBeNull();
    const logout = api.calls.find((call) => call.key === 'POST /api/auth/logout');
    expect(new Headers(logout?.init.headers).get('X-XSRF-TOKEN')).toBe('test-csrf');
  });

  it('로그아웃이 실패하면 이동하지 않고 오류를 알린다(로그인 상태 유지)', async () => {
    const assign = vi.spyOn(browserNavigation, 'assign').mockImplementation(() => undefined);
    mockAuthApi({ user: userFixture, routes: { 'POST /api/auth/logout': () => problemResponse(500, 'INTERNAL_ERROR') } });
    const { header } = renderHeader();

    fireEvent.click(await within(header).findByRole('button', { name: '로그아웃' }));

    expect(await within(header).findByText('로그아웃하지 못했어요. 잠시 후 다시 시도해 주세요.')).toBeTruthy();
    expect(assign).not.toHaveBeenCalled();
    expect(within(header).getByText('영사기사')).toBeTruthy();
    expect(within(header).getByRole('button', { name: '로그아웃' })).toBeTruthy();
  });

  it('/api/me 가 5xx 면 로그인 링크를 둔다(상태를 모름)', async () => {
    mockAuthApi({ routes: { 'GET /api/me': () => problemResponse(503, 'EXTERNAL_UNAVAILABLE') } });
    const { header } = renderHeader();
    expect(await within(header).findByRole('link', { name: '로그인' })).toBeTruthy();
  });
});
