import { act, screen, waitFor, within } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { currentUserQueryKey } from '../../auth/session';
import { clickAndCheckPrevented } from '../../test/clickLink';
import { recordFixture, recordPage, recordSummary } from '../../test/fixtures';
import { jsonResponse, mockAuthApi, noContentResponse, problemResponse, userFixture, type Route } from '../../test/mockApi';
import { renderRoute } from '../../test/renderRoute';

const LIST = 'GET /api/records';

const records = [
  recordSummary({ id: 1, title: '겨울의 영사기사', watchedDate: '2026-12-09', emotions: ['SAD', 'LINGERING'] }),
  recordSummary({ id: 2, title: '등대 아래 상영회', watchedDate: '2026-12-01', oneLiner: null, thumbnailUrl: null, nickname: '관객', rating: 3 }),
  recordSummary({ id: 3, title: '소금꽃', watchedDate: '2026-11-20', nickname: '관객' }),
];

function mockList(reply: Route = () => jsonResponse(recordPage(records)), options: Parameters<typeof mockAuthApi>[0] = {}) {
  return mockAuthApi({ ...options, routes: { [LIST]: reply, ...options.routes } });
}

function listCalls(api: ReturnType<typeof mockAuthApi>) {
  return api.calls.filter((call) => call.key === LIST).map((call) => Object.fromEntries(new URLSearchParams(call.search)));
}

function stubs() {
  return within(screen.getByRole('region', { name: '감상평 목록' }))
    .getAllByRole('link')
    .filter((link) => /^\/records\/\d+$/.test(link.getAttribute('href') ?? ''));
}

describe('RecordsPage 목록', () => {
  it('스텁마다 상세로 가는 링크 하나를 두고 제목·별점·감정·한줄평·감상일·작성자를 적는다', async () => {
    const api = mockList();
    renderRoute('/records');

    await screen.findByText('등대 아래 상영회');
    expect(listCalls(api)).toEqual([{ page: '0', size: '20', sort: 'latest', filter: 'all' }]);
    expect(stubs().map((link) => link.getAttribute('href'))).toEqual(['/records/1', '/records/2', '/records/3']);
    const name = (stubs()[0]?.textContent ?? '').replace(/\s+/g, ' ');
    expect(name).toContain('겨울의 영사기사');
    expect(name).toContain('별점 4.5');
    expect(name).toContain('감정 슬픔 여운');
    expect(name).toContain('필름이 끊기는 소리까지 따뜻했다.');
    expect(name).toContain('감상일 2026.12.09');
    expect(name).toContain('작성자 영사기사');
    expect(screen.getByText(/편의 감상평이 기록되어 있어요/).textContent).toBe('3편의 감상평이 기록되어 있어요');
    expect(document.title).toBe('감상평 — 무라벨');
    expect(document.querySelector('meta[name="robots"]')).toBeNull();
  });

  it('최신순은 감상일의 연·월로 묶고, 다른 정렬은 묶지 않는다', async () => {
    mockList();
    const { router } = renderRoute('/records');
    const december = await screen.findByRole('region', { name: '2026년 12월' });
    expect(within(december).getAllByRole('link')).toHaveLength(2);
    expect(within(screen.getByRole('region', { name: '2026년 11월' })).getAllByRole('link')).toHaveLength(1);

    await act(() => router.navigate('/records?sort=title'));
    await screen.findByText('소금꽃');
    expect(screen.queryByRole('heading', { name: /년 \d+월/ })).toBeNull();
  });

  it('스텁을 누르면 라우터로 상세에 가고, 뒤로 가면 같은 조건의 목록이 캐시로 바로 보인다', async () => {
    const api = mockList(undefined, { routes: { 'GET /api/records/1': () => jsonResponse({ ...recordFixture, id: 1 }) } });
    const { router } = renderRoute('/records?page=1&sort=rating');
    await screen.findByText('소금꽃');
    const first = stubs()[0];
    if (!first) throw new Error('스텁이 없습니다');
    expect(clickAndCheckPrevented(first)).toBe(true);

    const back = await screen.findByRole('link', { name: '목록으로' });
    expect(back.getAttribute('href')).toBe('/records?page=1&sort=rating');
    await act(() => router.navigate(-1));
    expect(router.state.location.search).toBe('?page=1&sort=rating');
    expect(screen.getByText('소금꽃')).toBeTruthy();
    expect(listCalls(api)).toHaveLength(1);
  });

  it('사용자가 쓴 글은 HTML 로 해석하지 않는다', async () => {
    const evil = '<img src=x onerror="alert(1)"> & <b>굵게</b>';
    mockList(() => jsonResponse(recordPage([recordSummary({ id: 1, title: evil, oneLiner: evil, nickname: evil })])));
    renderRoute('/records');
    expect(await screen.findAllByText(evil)).toHaveLength(3);
    expect(document.querySelector('img[src="x"]')).toBeNull();
  });
});

describe('RecordsPage URL 상태', () => {
  it('허용 밖 값은 API 에 보내지 않고 기본값으로 본다', async () => {
    const api = mockList();
    renderRoute('/records?page=-3&sort=oldest&filter=everyone');
    await screen.findByText('소금꽃');
    expect(listCalls(api)).toEqual([{ page: '0', size: '20', sort: 'latest', filter: 'all' }]);
  });

  it('정렬·보기를 바꾸는 링크는 첫 페이지로 가고 나머지 조건은 지킨다', async () => {
    const api = mockList(undefined, { user: userFixture });
    const { router } = renderRoute('/records?page=4&sort=rating&filter=mine');
    const sort = screen.getByRole('navigation', { name: '정렬' });
    expect(within(sort).getByRole('link', { name: '별점순' }).getAttribute('aria-current')).toBe('true');
    expect(within(sort).getByRole('link', { name: '제목순' }).getAttribute('href')).toBe('/records?sort=title&filter=mine');
    await screen.findByText('소금꽃');
    const view = screen.getByRole('navigation', { name: '보기' });
    expect(within(view).getByRole('link', { name: '내 감상평' }).getAttribute('aria-current')).toBe('true');
    expect(clickAndCheckPrevented(within(view).getByRole('link', { name: '전체' }))).toBe(true);
    await waitFor(() => {
      expect(router.state.location.search).toBe('?sort=rating');
    });
    await waitFor(() => {
      expect(listCalls(api).at(-1)).toEqual({ page: '0', size: '20', sort: 'rating', filter: 'all' });
    });
  });

  it('번호·이전·다음 링크로 페이지를 옮기고, 포커스를 결과 영역으로 옮긴다', async () => {
    const api = mockList((_init, url) =>
      jsonResponse(recordPage(records, { page: Number(url.searchParams.get('page')), totalElements: 190, totalPages: 10 })),
    );
    renderRoute('/records?page=5&sort=title');
    const pages = await screen.findByRole('navigation', { name: '페이지' });
    const hrefs = within(pages).getAllByRole('link').map((link) => [link.textContent, link.getAttribute('href')]);
    expect(hrefs).toEqual([
      ['이전', '/records?page=4&sort=title'],
      ['1', '/records?sort=title'],
      ['5', '/records?page=4&sort=title'],
      ['6', '/records?page=5&sort=title'],
      ['7', '/records?page=6&sort=title'],
      ['10', '/records?page=9&sort=title'],
      ['다음', '/records?page=6&sort=title'],
    ]);
    expect(within(pages).getByRole('link', { name: '6페이지' }).getAttribute('aria-current')).toBe('page');

    expect(clickAndCheckPrevented(within(pages).getByRole('link', { name: '다음' }))).toBe(true);
    await waitFor(() => {
      expect(listCalls(api).at(-1)?.page).toBe('6');
    });
    expect(document.activeElement).toBe(screen.getByRole('region', { name: '감상평 목록' }));
  });

  it('한 페이지뿐이면 페이지 링크를 두지 않는다', async () => {
    mockList();
    renderRoute('/records');
    await screen.findByText('소금꽃');
    expect(screen.queryByRole('navigation', { name: '페이지' })).toBeNull();
  });

  it('마지막 페이지를 넘는 주소면 돌아갈 링크를 준다', async () => {
    mockList(() => jsonResponse(recordPage([], { page: 99, totalElements: 45, totalPages: 3, first: false })));
    renderRoute('/records?page=99&sort=rating');
    expect(await screen.findByRole('heading', { name: '이 페이지에는 감상평이 없어요' })).toBeTruthy();
    expect(screen.getByRole('link', { name: '마지막 페이지로' }).getAttribute('href')).toBe('/records?page=2&sort=rating');
    expect(screen.getByRole('link', { name: '첫 페이지로' }).getAttribute('href')).toBe('/records?sort=rating');
  });
});

describe('RecordsPage 로그인 상태', () => {
  it('비로그인이면 "내 감상평"과 등록 버튼이 없다', async () => {
    mockList();
    renderRoute('/records');
    await screen.findByText('소금꽃');
    expect(screen.queryByRole('link', { name: '내 감상평' })).toBeNull();
    expect(screen.queryByRole('link', { name: '감상평 등록' })).toBeNull();
  });

  it('로그인했으면 "내 감상평"과 등록 버튼(서버 렌더링 화면이라 일반 링크)이 있고, 내 감상평에는 작성자를 적지 않는다', async () => {
    mockList(undefined, { user: userFixture });
    renderRoute('/records?filter=mine');
    await screen.findByText('소금꽃');
    const create = screen.getByRole('link', { name: '감상평 등록' });
    expect(create.getAttribute('href')).toBe('/records/new');
    expect(clickAndCheckPrevented(create)).toBe(false);
    expect(screen.getByText(/내가 남긴 감상평/).textContent).toBe('내가 남긴 감상평 3편');
    expect(stubs()[0]?.textContent).not.toContain('작성자');
    expect(document.title).toBe('내 감상평 — 무라벨');
  });

  it('비로그인으로 filter=mine 을 열면 API 를 부르지 않고 원래 주소를 next 로 붙여 로그인 화면으로 보낸다', async () => {
    const api = mockList();
    const { router } = renderRoute('/records?filter=mine&sort=rating');
    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/auth/login');
    });
    expect(new URLSearchParams(router.state.location.search).get('next')).toBe('/records?filter=mine&sort=rating');
    expect(listCalls(api)).toHaveLength(0);
  });

  it('로그인 확인이 끝난 뒤에 목록을 부른다', async () => {
    let answerMe: (response: Response) => void = () => undefined;
    const api = mockList(undefined, {
      routes: { 'GET /api/me': () => new Promise<Response>((resolve) => { answerMe = resolve; }) },
    });
    renderRoute('/records');
    expect(screen.getAllByText('감상평을 불러오는 중이에요').length).toBeGreaterThan(0);
    await new Promise((resolve) => setTimeout(resolve, 20));
    expect(api.keys()).toEqual(['GET /api/me']);

    answerMe(jsonResponse(userFixture));
    await screen.findByText('소금꽃');
    expect(api.keys()).toEqual(['GET /api/me', LIST]);
  });

  it('액세스 토큰이 만료돼 있으면 재발급을 마친 뒤에 목록을 부른다', async () => {
    let rotated = false;
    const api = mockList(undefined, {
      routes: {
        'GET /api/me': () => (rotated ? jsonResponse(userFixture) : problemResponse(401, 'UNAUTHENTICATED')),
        'POST /api/auth/refresh': () => {
          rotated = true;
          return noContentResponse();
        },
      },
    });
    renderRoute('/records');
    await screen.findByText('소금꽃');
    expect(api.keys()).toEqual(['GET /api/me', 'GET /api/auth/csrf', 'POST /api/auth/refresh', 'GET /api/me', LIST]);
  });

  it('화면을 오래 열어 둔 뒤 조건을 바꿔도 로그인 상태를 다시 확인한 뒤에 목록을 부른다', async () => {
    const api = mockList(undefined, { user: userFixture });
    const { router, queryClient } = renderRoute('/records');
    await screen.findByText('소금꽃');
    queryClient.getQueryCache().find({ queryKey: currentUserQueryKey })?.setState({ dataUpdatedAt: 0 });

    await act(() => router.navigate('/records?sort=title'));
    await waitFor(() => {
      expect(listCalls(api)).toHaveLength(2);
    });
    expect(api.keys()).toEqual(['GET /api/me', LIST, 'GET /api/me', LIST]);
  });

  it.each([
    ['서버 오류', () => problemResponse(503, 'EXTERNAL_UNAVAILABLE')],
    ['네트워크 오류', () => Promise.reject<Response>(new TypeError('Failed to fetch'))],
  ])('로그인 확인이 %s로 실패해도 공개 목록을 보인다', async (_name, me) => {
    mockList(undefined, { routes: { 'GET /api/me': me } });
    renderRoute('/records');
    expect(await screen.findByText('소금꽃')).toBeTruthy();
    expect(screen.queryByRole('link', { name: '감상평 등록' })).toBeNull();
  });

  it('로그인 상태가 바뀌면 이전 사용자의 응답을 쓰지 않고 다시 부른다', async () => {
    const api = mockList(undefined, { user: userFixture });
    const { queryClient } = renderRoute('/records');
    await screen.findByText('소금꽃');
    act(() => {
      queryClient.setQueryData(currentUserQueryKey, null);
    });
    await waitFor(() => {
      expect(listCalls(api)).toHaveLength(2);
    });
  });
});

describe('RecordsPage 빈 목록·오류', () => {
  it('전체가 비었으면 안내하고, 비로그인이면 등록 링크를 두지 않는다', async () => {
    mockList(() => jsonResponse(recordPage([], { totalPages: 0 })));
    renderRoute('/records');
    expect(await screen.findByRole('heading', { name: '아직 기록된 감상평이 없어요' })).toBeTruthy();
    expect(screen.queryByRole('link', { name: '첫 감상평 등록하기' })).toBeNull();
  });

  it('내 감상평이 비었으면 다른 문구와 등록·전체 보기 링크를 둔다', async () => {
    mockList(() => jsonResponse(recordPage([], { totalPages: 0 })), { user: userFixture });
    renderRoute('/records?filter=mine&sort=title');
    expect(await screen.findByRole('heading', { name: '아직 내가 남긴 감상평이 없어요' })).toBeTruthy();
    expect(screen.getByRole('link', { name: '첫 감상평 등록하기' }).getAttribute('href')).toBe('/records/new');
    expect(screen.getByRole('link', { name: '전체 감상평 보기' }).getAttribute('href')).toBe('/records?sort=title');
  });

  it('실패하면 오류 화면을 보이고, 다시 시도하면 목록을 그린다', async () => {
    let fail = true;
    mockList(() => (fail ? problemResponse(500, 'INTERNAL_ERROR') : jsonResponse(recordPage(records))));
    renderRoute('/records');
    expect(await screen.findByRole('heading', { name: '감상평을 불러오지 못했어요' })).toBeTruthy();
    expect(document.querySelector('meta[name="robots"]')?.getAttribute('content')).toBe('noindex');
    fail = false;
    act(() => {
      screen.getByRole('button', { name: '다시 시도' }).click();
    });
    expect(await screen.findByText('소금꽃')).toBeTruthy();
  });
});

describe('RecordsPage 삭제 안내', () => {
  it('넘어온 안내를 보이고 스크린리더에 알린 뒤, 새로고침해도 다시 나오지 않게 history state 를 지운다', async () => {
    mockList();
    const { router } = renderRoute({ pathname: '/records', state: { recordNotice: 'deleted' } });
    expect(await screen.findByText('감상평을 삭제했어요', { selector: 'p *' })).toBeTruthy();
    await waitFor(() => {
      expect(screen.getAllByRole('status').map((region) => region.textContent)).toContain('감상평을 삭제했어요');
    });
    expect(router.state.location.state).toBeNull();

    // 조건을 바꾸면 거둔다.
    await act(() => router.navigate('/records?sort=title'));
    await waitFor(() => {
      expect(screen.queryByText('감상평을 삭제했어요')).toBeNull();
    });
  });

  it('모르는 history state 는 무시한다', async () => {
    mockList();
    renderRoute({ pathname: '/records', state: { recordNotice: '<b>무언가</b>' } });
    await screen.findByText('소금꽃');
    expect(screen.queryByText(/무언가/)).toBeNull();
  });
});
