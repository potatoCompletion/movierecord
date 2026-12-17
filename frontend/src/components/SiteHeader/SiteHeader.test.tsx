import { focusManager, QueryClientProvider } from '@tanstack/react-query';
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { createMemoryRouter, RouterProvider } from 'react-router';
import { describe, expect, it, vi } from 'vitest';
import { createQueryClient } from '../../app/queryClient';
import { bindSessionToQueryClient, currentUserQueryKey } from '../../auth/session';
import { readDraft, writeDraft } from '../../lib/draftStorage';
import { browserNavigation } from '../../lib/navigation';
import {
  adminFixture,
  jsonResponse,
  mockAuthApi,
  noContentResponse,
  problemResponse,
  userFixture,
} from '../../test/mockApi';
import { clickAndCheckPrevented } from '../../test/clickLink';
import { renderRoute } from '../../test/renderRoute';
import { LOGOUT_MESSAGES } from './HeaderAccount';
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
  return { header: screen.getByRole('banner'), queryClient, router };
}

/** react-query 가 창 포커스를 되찾았다고 보게 한다. */
function refocusWindow() {
  focusManager.setFocused(false);
  focusManager.setFocused(true);
  focusManager.setFocused(undefined);
}

function searchParts() {
  const form = screen.getByRole('search');
  if (!(form instanceof HTMLFormElement)) throw new Error('검색 영역이 form 이 아닙니다');
  const input = within(form).getByRole('searchbox', { name: '검색' });
  if (!(input instanceof HTMLInputElement)) throw new Error('검색 입력란이 input 이 아닙니다');
  return { form, input };
}

describe('SiteHeader 공통 구성', () => {
  it('로고는 서버 헤더와 같은 이미지이고 홈(/)으로 가는 링크다', () => {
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

  it.each([
    ['Murabel', '/'],
    ['홈', '/'],
    ['감상평', '/records'],
    ['마이페이지', '/my-page'],
  ])('%s 링크는 라우터로 %s 에 간다(기본 동작을 막아 페이지를 다시 받지 않는다)', async (name, href) => {
    mockAuthApi();
    const { header, router } = renderHeader('/person/1');
    const link = within(header).getByRole('link', { name });
    expect(link.getAttribute('href')).toBe(href);
    expect(clickAndCheckPrevented(link)).toBe(true);
    await waitFor(() => {
      expect(router.state.location.pathname).toBe(href);
    });
  });

  it('로그인했을 때의 마이페이지 링크 두 곳도 라우터로 간다', async () => {
    mockAuthApi({ user: userFixture });
    const { header, router } = renderHeader('/person/1');
    await within(header).findByText(userFixture.nickname);
    const links = within(header).getAllByRole('link', { name: '마이페이지' });
    expect(links).toHaveLength(2);
    for (const link of links) {
      await act(() => router.navigate('/person/1'));
      expect(clickAndCheckPrevented(link)).toBe(true);
      await waitFor(() => {
        expect(router.state.location.pathname).toBe('/my-page');
      });
    }
  });

  it('실제 라우트에서 로고를 누르면 헤더를 다시 그리지 않고 홈 화면으로 바뀐다', async () => {
    mockAuthApi();
    const { router } = renderRoute('/no-such-page');
    expect(screen.getByRole('heading', { name: '페이지를 찾을 수 없어요' })).toBeTruthy();
    const header = screen.getByRole('banner');
    expect(clickAndCheckPrevented(within(header).getByRole('link', { name: 'Murabel' }))).toBe(true);
    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/');
    });
    // 같은 헤더 DOM 이 남아 있다(전체 새로고침이면 문서가 새로 만들어진다).
    expect(screen.getByRole('banner')).toBe(header);
    expect(screen.queryByRole('heading', { name: '페이지를 찾을 수 없어요' })).toBeNull();
  });

  it('검색 폼은 스크립트 없이도 검색 화면(GET /search?q=)으로 제출되는 형태다', () => {
    mockAuthApi();
    renderHeader();
    const { form, input } = searchParts();
    expect(form.getAttribute('action')).toBe('/search');
    expect(form.getAttribute('method')).toBe('get');
    expect(input.name).toBe('q');
    expect(input.placeholder).toBe('영화, TV, 인물 검색...');
    expect(within(form).getByRole('button', { name: '검색' }).getAttribute('type')).toBe('submit');
  });

  it('검색어가 비어 있거나 공백뿐이면 이동하지 않고 입력란에 포커스를 둔다', () => {
    mockAuthApi();
    const renderHeaderResult = renderHeader();
    const { form, input } = searchParts();

    const { router } = renderHeaderResult;
    expect(fireEvent.submit(form)).toBe(false);

    fireEvent.change(input, { target: { value: '   ' } });
    expect(fireEvent.submit(form)).toBe(false);
    expect(document.activeElement).toBe(input);
    expect(router.state.location.pathname).toBe('/person/1');
  });

  it('검색어 앞뒤 공백을 지우고 라우터로 검색 화면에 간다(페이지를 다시 받지 않는다)', async () => {
    mockAuthApi();
    const { router } = renderHeader();
    const { form, input } = searchParts();

    fireEvent.change(input, { target: { value: '  기생충 & 괴물 ' } });
    expect(fireEvent.submit(form)).toBe(false);
    expect(input.value).toBe('기생충 & 괴물');
    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/search');
    });
    expect(new URLSearchParams(router.state.location.search).get('q')).toBe('기생충 & 괴물');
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
    // GET /api/me 401 → 재발급 1회(401) → 비로그인 확정. 더 부르지 않는다.
    expect(api.keys()).toEqual(['GET /api/me', 'GET /api/auth/csrf', 'POST /api/auth/refresh']);
  });

  it('로그인 링크는 next 를 유지한 채 라우터로 SPA 로그인 화면에 간다', async () => {
    mockAuthApi();
    const { header, router } = renderHeader('/movie/1?from=home');
    const login = await within(header).findByRole('link', { name: '로그인' });
    expect(clickAndCheckPrevented(login)).toBe(true);
    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/auth/login');
    });
    expect(new URLSearchParams(router.state.location.search).get('next')).toBe('/movie/1?from=home');
  });

  it('회원가입 화면의 로그인 링크는 next 없이 로그인 화면으로 간다', async () => {
    mockAuthApi();
    const { header, router } = renderHeader('/auth/signup');
    const login = await within(header).findByRole('link', { name: '로그인' });
    expect(login.getAttribute('href')).toBe('/auth/login');
    expect(clickAndCheckPrevented(login)).toBe(true);
    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/auth/login');
    });
    expect(router.state.location.search).toBe('');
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

  it('ADMIN 이면 관리자 페이지 링크를 두고 라우터로 간다', async () => {
    mockAuthApi({ user: adminFixture });
    const { header, router } = renderHeader();
    const admin = await within(header).findByRole('link', { name: '관리자 페이지' });
    expect(admin.getAttribute('href')).toBe('/admin/members');
    expect(clickAndCheckPrevented(admin)).toBe(true);
    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/admin/members');
    });
  });

  it('액세스 토큰이 만료됐어도 재발급에 성공하면 로그인 상태로 보인다', async () => {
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

  it('로그아웃이 성공하면 이 브라우저의 감상평 임시 저장을 모두 지운다', async () => {
    const assign = vi.spyOn(browserNavigation, 'assign').mockImplementation(() => undefined);
    mockAuthApi({ user: userFixture, routes: { 'POST /api/auth/logout': () => noContentResponse() } });
    writeDraft({ userId: userFixture.id, recordId: null }, { title: '쓰던 글' }, Date.now());
    writeDraft({ userId: 1, recordId: 7 }, { title: '다른 사용자의 글' }, Date.now());
    const { header } = renderHeader();

    fireEvent.click(await within(header).findByRole('button', { name: '로그아웃' }));

    await waitFor(() => {
      expect(assign).toHaveBeenCalledWith('/');
    });
    expect(JSON.stringify(localStorage)).not.toContain('글');
  });

  it('로그아웃이 실패하면 이동하지 않고 오류를 알린다(로그인 상태와 임시 저장 유지)', async () => {
    const assign = vi.spyOn(browserNavigation, 'assign').mockImplementation(() => undefined);
    writeDraft({ userId: userFixture.id, recordId: null }, { title: '쓰던 글' }, Date.now());
    mockAuthApi({ user: userFixture, routes: { 'POST /api/auth/logout': () => problemResponse(500, 'INTERNAL_ERROR') } });
    const { header } = renderHeader();

    fireEvent.click(await within(header).findByRole('button', { name: '로그아웃' }));

    expect(await within(header).findByText(LOGOUT_MESSAGES.failed)).toBeTruthy();
    expect(assign).not.toHaveBeenCalled();
    expect(readDraft({ userId: userFixture.id, recordId: null })).not.toBeNull();
    expect(within(header).getByText('영사기사')).toBeTruthy();
    expect(within(header).getByRole('button', { name: '로그아웃' })).toBeTruthy();
  });

  it('로그아웃이 두 번째로 실패하면 서버 화면의 대체 경로(POST /auth/logout, CSRF 헤더)로 쿠키를 지우고 이동한다', async () => {
    const assign = vi.spyOn(browserNavigation, 'assign').mockImplementation(() => undefined);
    const api = mockAuthApi({
      user: userFixture,
      routes: {
        'POST /api/auth/logout': () => problemResponse(500, 'INTERNAL_ERROR'),
        'POST /auth/logout': () => new Response(null, { status: 302, headers: { location: '/' } }),
      },
    });
    const { header } = renderHeader();
    fireEvent.click(await within(header).findByRole('button', { name: '로그아웃' }));
    await within(header).findByText(LOGOUT_MESSAGES.failed);
    expect(api.keys()).not.toContain('POST /auth/logout');

    fireEvent.click(within(header).getByRole('button', { name: '로그아웃' }));

    await waitFor(() => {
      expect(assign).toHaveBeenCalledWith('/');
    });
    const fallback = api.calls.find((call) => call.key === 'POST /auth/logout');
    expect(new Headers(fallback?.init.headers).get('X-XSRF-TOKEN')).toBe('test-csrf');
    expect(fallback?.init.redirect).toBe('manual');
  });

  it('대체 경로까지 실패하면 새로고침을 안내한다', async () => {
    vi.spyOn(browserNavigation, 'assign').mockImplementation(() => undefined);
    mockAuthApi({
      user: userFixture,
      routes: {
        'POST /api/auth/logout': () => problemResponse(500, 'INTERNAL_ERROR'),
        'POST /auth/logout': () => new Response('error', { status: 500 }),
      },
    });
    const { header } = renderHeader();
    fireEvent.click(await within(header).findByRole('button', { name: '로그아웃' }));
    await within(header).findByText(LOGOUT_MESSAGES.failed);
    fireEvent.click(within(header).getByRole('button', { name: '로그아웃' }));
    expect(await within(header).findByText(LOGOUT_MESSAGES.failedAgain)).toBeTruthy();
  });

  it.each([
    ['/api/me 503', { 'GET /api/me': () => problemResponse(503, 'EXTERNAL_UNAVAILABLE') }],
    ['재발급 429', { 'POST /api/auth/refresh': () => problemResponse(429, 'RATE_LIMITED') }],
  ])('%s 처럼 로그인 상태를 모르면 로그인 링크도 로그아웃 버튼도 두지 않는다', async (_name, routes) => {
    const api = mockAuthApi({ routes });
    const { header } = renderHeader();
    await waitFor(() => {
      expect(api.calls.length).toBeGreaterThan(0);
    });
    // 실패한 확인은 react-query 가 한 번 다시 시도할 수 있다. 끝날 때까지 기다린 뒤 본다.
    await waitFor(() => {
      expect(within(header).queryByRole('link', { name: '로그인' })).toBeNull();
      expect(within(header).queryByRole('button', { name: '로그아웃' })).toBeNull();
    });
  });

  it('비로그인 화면 한 번 로드의 인증 요청은 3건이고, 창 포커스로 다시 확인하지 않는다', async () => {
    const api = mockAuthApi();
    const { header, queryClient } = renderHeader();
    await within(header).findByRole('link', { name: '로그인' });
    expect(api.keys()).toEqual(['GET /api/me', 'GET /api/auth/csrf', 'POST /api/auth/refresh']);

    // 1분(staleTime)이 지난 것처럼 만든 뒤 포커스를 돌려줘도 비로그인이면 다시 부르지 않는다.
    queryClient.getQueryCache().getAll().forEach((query) => {
      query.setState({ dataUpdatedAt: 0 });
    });
    refocusWindow();
    await new Promise((resolve) => setTimeout(resolve, 50));
    expect(api.keys()).toHaveLength(3);
  });

  it('로그인 상태면 창 포커스 때 다시 확인한다', async () => {
    const api = mockAuthApi({ user: userFixture });
    const { header, queryClient } = renderHeader();
    await within(header).findByText('영사기사');
    queryClient.getQueryCache().getAll().forEach((query) => {
      query.setState({ dataUpdatedAt: 0 });
    });
    refocusWindow();
    await waitFor(() => {
      expect(api.keys().filter((key) => key === 'GET /api/me')).toHaveLength(2);
    });
  });
});
