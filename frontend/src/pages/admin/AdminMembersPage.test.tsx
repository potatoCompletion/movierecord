import { act, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { currentUserQueryKey } from '../../auth/session';
import { clickAndCheckPrevented } from '../../test/clickLink';
import { SOCIAL_USERNAMES } from '../../test/fixtures';
import { adminFixture, jsonResponse, mockAuthApi, problemResponse, userFixture } from '../../test/mockApi';
import { renderRoute } from '../../test/renderRoute';
import { ACTIVE_LOCAL, LIST, mockMembers, PENDING_LOCAL, SELF } from '../../test/mockMembers';

const PATH = '/admin/members';
const WITHDRAWN_PATH = '/admin/members?view=withdrawn';

function rowsOf(table: HTMLElement) {
  return within(table)
    .getAllByRole('row')
    .slice(1)
    .map((row) => Array.from(row.children, (cell) => cell.textContent));
}

function robots() {
  return document.querySelector('meta[name="robots"]')?.getAttribute('content');
}

describe('회원 관리 접근', () => {
  it.each([PATH, WITHDRAWN_PATH])('비로그인으로 %s 를 열면 회원 API 를 부르지 않고 next 를 붙여 로그인 화면으로 보낸다', async (path) => {
    const api = mockMembers({ user: null });
    const { router } = renderRoute(path);
    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/auth/login');
    });
    expect(new URLSearchParams(router.state.location.search).get('next')).toBe(path);
    expect(api.count(LIST)).toBe(0);
  });

  it.each([
    ['429', () => problemResponse(429, 'RATE_LIMITED')],
    ['5xx', () => problemResponse(503, 'EXTERNAL_UNAVAILABLE')],
    ['네트워크 오류', () => Promise.reject<Response>(new TypeError('Failed to fetch'))],
  ])('로그인 확인이 %s 로 실패하면 보내지 않고 다시 시도하게 한다', async (_name, failure) => {
    let fail = true;
    const api = mockMembers({ routes: { 'GET /api/me': () => (fail ? failure() : jsonResponse(adminFixture)) } });
    const { router } = renderRoute(PATH);
    expect(await screen.findByRole('heading', { name: '로그인 상태를 확인하지 못했어요' })).toBeTruthy();
    expect(router.state.location.pathname).toBe(PATH);
    expect(api.count(LIST)).toBe(0);
    fail = false;
    fireEvent.click(screen.getByRole('button', { name: '다시 시도' }));
    expect(await screen.findByRole('table', { name: /활성 회원/ })).toBeTruthy();
  });

  it('일반 사용자에게는 안내와 홈 링크, noindex 를 보이고 회원 API 를 부르지 않는다', async () => {
    const api = mockMembers({ user: userFixture });
    renderRoute(PATH);
    expect(await screen.findByRole('heading', { level: 1, name: '관리자만 볼 수 있는 화면이에요' })).toBeTruthy();
    const main = screen.getByRole('main');
    expect(within(main).getByRole('link', { name: '홈으로 가기' }).getAttribute('href')).toBe('/');
    expect(robots()).toBe('noindex');
    expect(api.count(LIST)).toBe(0);
  });

  it('API 가 403 FORBIDDEN 을 주면(역할이 바뀜) 같은 안내를 보이고 로그인 상태를 다시 확인한다', async () => {
    const api = mockMembers({ routes: { [LIST]: () => problemResponse(403, 'FORBIDDEN') } });
    renderRoute(PATH);
    expect(await screen.findByRole('heading', { name: '관리자만 볼 수 있는 화면이에요' })).toBeTruthy();
    expect(robots()).toBe('noindex');
    await waitFor(() => {
      expect(api.count('GET /api/me')).toBe(2);
    });
    expect(api.count(LIST)).toBe(1);
  });

  it('관리자에게는 noindex 가 없고 제목에 회원 정보가 없다', async () => {
    mockMembers();
    renderRoute(PATH);
    await screen.findByRole('table', { name: /활성 회원/ });
    expect(robots()).toBeUndefined();
    expect(document.title).toBe('회원 관리 — 무라벨');
  });
});

describe('회원 관리 탭', () => {
  it('주소가 있는 링크 둘이고 지금 화면만 aria-current 다. 탈퇴 회원은 status=WITHDRAWN 으로 조회한다', async () => {
    const api = mockMembers();
    const { router } = renderRoute(PATH);
    await screen.findByRole('table', { name: /활성 회원/ });
    const nav = screen.getByRole('navigation', { name: '회원 관리' });
    const state = () =>
      within(nav).getAllByRole('link').map((link) => [link.textContent, link.getAttribute('href'), link.getAttribute('aria-current')]);
    expect(state()).toEqual([
      ['회원 목록', PATH, 'page'],
      ['탈퇴 회원', WITHDRAWN_PATH, null],
    ]);
    expect(clickAndCheckPrevented(within(nav).getByRole('link', { name: '탈퇴 회원' }))).toBe(true);
    expect(await screen.findByRole('table', { name: /탈퇴 회원/ })).toBeTruthy();
    expect(router.state.location.search).toBe('?view=withdrawn');
    expect(state().map(([, , current]) => current)).toEqual([null, 'page']);
    expect(api.calls.filter((call) => call.key === LIST).map((call) => call.search)).toEqual(['', '?status=WITHDRAWN']);
    expect(document.title).toBe('탈퇴 회원 — 무라벨');
  });

  it.each(['?view=all', '?view=', '?view=WITHDRAWN'])('허용 밖 값(%s)은 회원 목록으로 본다', async (search) => {
    const api = mockMembers();
    renderRoute(PATH + search);
    expect(await screen.findByRole('table', { name: /활성 회원/ })).toBeTruthy();
    expect(screen.getByRole('link', { name: '회원 목록' }).getAttribute('aria-current')).toBe('page');
    expect(api.calls.find((call) => call.key === LIST)?.search).toBe('');
  });
});

describe('회원 목록', () => {
  it('한 번의 조회를 승인 대기와 활성 회원으로 나누고 항목을 보인다', async () => {
    const api = mockMembers();
    renderRoute(PATH);
    const pending = await screen.findByRole('table', { name: '승인 대기 2명' });
    const active = screen.getByRole('table', { name: '활성 회원 4명' });
    expect(api.count(LIST)).toBe(1);

    expect(within(active).getAllByRole('columnheader').map((header) => header.textContent)).toEqual([
      '닉네임', '이름', '로그인 방법', '가입일', '최근 로그인', '관리',
    ]);
    const rows = rowsOf(active);
    expect(rows.map((cells) => cells.slice(1, 5))).toEqual([
      ['가짜관리자', '아이디 booth_admin', '2026.11.02', '2026.12.16 23:59'],
      ['가짜이름11', '아이디 fake_user_11', '2026.11.02', '2026.12.16 23:59'],
      ['가짜이름31', '아이디 fake_user_31', '2026.11.02', '2026.12.16 23:59'],
      ['가짜이름32', '구글 로그인', '2026.11.02', '없음'],
    ]);
    expect(rows.map((cells) => cells[0])).toEqual(['관리인 관리자 본인', '가짜닉네임11 관리자', '가짜닉네임31', '가짜닉네임32']);
    expect(rowsOf(pending).map((cells) => cells.slice(0, 3))).toEqual([
      ['닉네임 없음', '가짜이름21', '네이버 로그인'],
      ['가짜닉네임22', '가짜이름22', '아이디 fake_user_22'],
    ]);
    expect(within(pending).getAllByRole('button', { name: /승인$/ })).toHaveLength(2);
    expect(within(active).queryByRole('button', { name: /승인$/ })).toBeNull();
  });

  it('승인 대기 회원이 없으면 구역을 두지 않는다', async () => {
    mockMembers({ members: [SELF, ACTIVE_LOCAL] });
    renderRoute(PATH);
    expect(await screen.findByRole('table', { name: '활성 회원 2명' })).toBeTruthy();
    expect(screen.queryByText(/승인 대기/)).toBeNull();
  });

  it('본인 행에는 처리 메뉴가 없고 다른 관리자 행에는 있다', async () => {
    mockMembers();
    renderRoute(PATH);
    const active = await screen.findByRole('table', { name: /활성 회원/ });
    const [, self, other] = within(active).getAllByRole('row');
    if (!self || !other) throw new Error('행이 없습니다');
    expect(within(self).queryByRole('button')).toBeNull();
    expect(within(other).getByRole('button', { name: /관리$/ })).toBeTruthy();
  });

  it.each([PATH, WITHDRAWN_PATH])('%s: 소셜 회원의 username 은 화면 어디에도 없다(속성과 확인 창 포함)', async (path) => {
    mockMembers();
    renderRoute(path);
    await screen.findAllByRole('table');
    const check = () => {
      const html = document.documentElement.outerHTML;
      for (const username of Object.values(SOCIAL_USERNAMES)) expect(html).not.toContain(username);
    };
    check();
    const buttons = screen.getAllByRole('button', { name: /(관리|복구)$/ });
    expect(buttons.length).toBeGreaterThan(0);
    for (const button of buttons) {
      fireEvent.click(button);
      const withdraw = screen.queryByRole('button', { name: '탈퇴' });
      if (withdraw) fireEvent.click(withdraw);
      check();
      fireEvent.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: '취소' }));
    }
  });

  it('탈퇴 회원에는 최근 로그인이 없고 복구가 있다', async () => {
    mockMembers();
    renderRoute(WITHDRAWN_PATH);
    const table = await screen.findByRole('table', { name: '탈퇴 회원 2명' });
    expect(within(table).getAllByRole('columnheader').map((header) => header.textContent)).toEqual([
      '닉네임', '이름', '로그인 방법', '가입일', '관리',
    ]);
    expect(rowsOf(table).map((cells) => cells.slice(0, 4))).toEqual([
      ['가짜닉네임41', '가짜이름41', '아이디 fake_user_41', '2026.11.02'],
      ['닉네임 없음', '가짜이름42', '구글 로그인', '2026.11.02'],
    ]);
    expect(within(table).getAllByRole('button', { name: /복구$/ })).toHaveLength(2);
  });
});

describe('회원 목록의 상태', () => {
  it.each([
    [PATH, '아직 회원이 없어요'],
    [WITHDRAWN_PATH, '탈퇴한 회원이 없어요'],
  ])('%s: 불러오는 중을 알리고, 비었으면 그렇게 보인다', async (path, empty) => {
    let finish: (response: Response) => void = () => undefined;
    mockMembers({ routes: { [LIST]: () => new Promise<Response>((resolve) => { finish = resolve; }) } });
    renderRoute(path);
    expect(await screen.findByText('회원 목록을 불러오는 중이에요')).toBeTruthy();
    await waitFor(() => {
      finish(jsonResponse([]));
      expect(screen.queryByText(empty)).toBeTruthy();
    });
    expect(screen.queryByRole('table')).toBeNull();
    expect(screen.queryByText('회원 목록을 불러오는 중이에요')).toBeNull();
  });

  it('승인 대기 회원만 있으면 활성 회원이 없다고 보인다', async () => {
    mockMembers({ members: [PENDING_LOCAL] });
    renderRoute(PATH);
    expect(await screen.findByRole('table', { name: '승인 대기 1명' })).toBeTruthy();
    expect(screen.getByText('활성 회원이 없어요')).toBeTruthy();
  });

  it.each([
    [PATH, '네트워크 오류', () => Promise.reject<Response>(new TypeError('Failed to fetch')), /네트워크에 연결/],
    [PATH, '429', () => problemResponse(429, 'RATE_LIMITED'), /요청이 너무 많아요/],
    [WITHDRAWN_PATH, '서버 오류', () => problemResponse(500, 'INTERNAL_ERROR'), /일시적인 오류/],
  ] as const)('%s: %s면 안내하고 다시 시도할 수 있다', async (path, _name, failure, message) => {
    let fail = true;
    const ok = jsonResponse([ACTIVE_LOCAL]);
    mockMembers({ routes: { [LIST]: () => (fail ? failure() : ok) } });
    renderRoute(path);
    expect(await screen.findByRole('heading', { name: '회원 목록을 불러오지 못했어요' })).toBeTruthy();
    expect(screen.getByText(message)).toBeTruthy();
    expect(robots()).toBe('noindex');
    fail = false;
    fireEvent.click(screen.getByRole('button', { name: '다시 시도' }));
    expect(await screen.findByRole('table')).toBeTruthy();
  });

  it('목록을 부르다 로그인이 만료됐으면 로그인 링크를 준다', async () => {
    mockMembers({ routes: { [LIST]: () => problemResponse(401, 'UNAUTHENTICATED') } });
    renderRoute(WITHDRAWN_PATH);
    expect(await screen.findByRole('heading', { name: '로그인이 만료됐어요' })).toBeTruthy();
    const login = within(screen.getByRole('main')).getByRole('link', { name: '로그인하기' });
    expect(login.getAttribute('href')).toBe(`/auth/login?next=${encodeURIComponent(WITHDRAWN_PATH)}`);
  });
});

describe('회원 정보의 캐시', () => {
  it('쿼리 키에 관리자 id 가 있고, 화면을 떠나면 캐시에서 바로 사라진다', async () => {
    mockMembers();
    const { router, queryClient } = renderRoute(PATH);
    await screen.findByRole('table', { name: /활성 회원/ });
    const keys = () => queryClient.getQueryCache().findAll({ queryKey: ['/api/admin/users'] }).map((query) => query.queryKey);
    expect(JSON.stringify(keys())).toContain(String(adminFixture.id));
    await act(() => router.navigate('/no-such-page'));
    await waitFor(() => {
      expect(keys()).toEqual([]);
    });
  });

  it('보는 중 다른 관리자로 로그인이 바뀌면 그 관리자로 다시 조회한다', async () => {
    const api = mockMembers();
    const { queryClient } = renderRoute(PATH);
    await screen.findByRole('table', { name: /활성 회원/ });
    act(() => {
      queryClient.setQueryData(currentUserQueryKey, { ...adminFixture, id: 9_200_099 });
    });
    await waitFor(() => {
      expect(api.count(LIST)).toBe(2);
    });
  });

  it('목록을 부르기 직전의 확인에서 관리자가 아니게 됐으면 회원 API 를 부르지 않는다', async () => {
    let me = adminFixture;
    const api = mockAuthApi({ routes: { 'GET /api/me': () => jsonResponse(me) } });
    const { queryClient, router } = renderRoute('/no-such-page');
    await waitFor(() => {
      expect(queryClient.getQueryData(currentUserQueryKey)).toBeTruthy();
    });
    me = { ...adminFixture, role: 'USER' };
    queryClient.setQueryData(currentUserQueryKey, adminFixture, { updatedAt: Date.now() - 30_000 });
    await act(() => router.navigate(PATH));
    expect(await screen.findByRole('heading', { name: '관리자만 볼 수 있는 화면이에요' })).toBeTruthy();
    expect(api.keys()).not.toContain(LIST);
  });
});
