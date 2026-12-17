import { act, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { getGetMyStatsQueryKey } from '../../api/generated/my-page/my-page';
import { clickAndCheckPrevented } from '../../test/clickLink';
import { myStatsFixture, recordFixture, recordPage, recordSummary } from '../../test/fixtures';
import { jsonResponse, mockAuthApi, noContentResponse, problemResponse, userFixture, type Route } from '../../test/mockApi';
import { renderRoute } from '../../test/renderRoute';

const LIST = 'GET /api/records';
const records = [
  recordSummary({ id: 1, title: '겨울의 영사기사', watchedDate: '2026-12-09', editable: true }),
  recordSummary({ id: 2, title: '소금꽃', watchedDate: '2026-11-20', editable: true }),
];
const manyPages: Route = (_init, url) =>
  jsonResponse(recordPage(records, { page: Number(url.searchParams.get('page')), totalElements: 190, totalPages: 10 }));

function mockMine(reply: Route = () => jsonResponse(recordPage(records)), routes: Record<string, Route> = {}) {
  return mockAuthApi({
    user: userFixture,
    routes: {
      [LIST]: reply,
      'GET /api/records/1': () => jsonResponse({ ...recordFixture, id: 1, editable: true }),
      'DELETE /api/records/1': () => noContentResponse(),
      ...routes,
    },
  });
}

function listCalls(api: ReturnType<typeof mockAuthApi>) {
  return api.calls.filter((call) => call.key === LIST).map((call) => Object.fromEntries(new URLSearchParams(call.search)));
}

describe('MyRecordsPage 목록', () => {
  it('내 기록만 20건씩 불러 월별로 묶고, 작성자는 적지 않는다', async () => {
    const api = mockMine();
    renderRoute('/my-page/records');
    const december = await screen.findByRole('region', { name: '2026년 12월' });
    expect(within(december).getByRole('link').getAttribute('href')).toBe('/records/1');
    expect(within(december).getByRole('link').textContent).not.toContain('작성자');
    expect(listCalls(api)).toEqual([{ page: '0', size: '20', sort: 'latest', filter: 'mine' }]);
    expect(screen.getByRole('heading', { level: 1, name: '내 기록' })).toBeTruthy();
    expect(document.title).toBe('내 기록 — 무라벨');
    expect(screen.queryByRole('navigation', { name: '보기' })).toBeNull();
  });

  it('정렬·페이지 링크는 이 화면의 주소다', async () => {
    const api = mockMine(manyPages);
    renderRoute('/my-page/records?page=5&sort=title');
    const pages = await screen.findByRole('navigation', { name: '페이지' });
    expect(listCalls(api)).toEqual([{ page: '5', size: '20', sort: 'title', filter: 'mine' }]);
    expect(within(pages).getByRole('link', { name: '이전' }).getAttribute('href')).toBe('/my-page/records?page=4&sort=title');
    expect(within(pages).getByRole('link', { name: '1페이지' }).getAttribute('href')).toBe('/my-page/records?sort=title');
    const sort = screen.getByRole('navigation', { name: '정렬' });
    expect(within(sort).getByRole('link', { name: '제목순' }).getAttribute('aria-current')).toBe('true');
    expect(within(sort).getByRole('link', { name: '별점순' }).getAttribute('href')).toBe('/my-page/records?sort=rating');

    expect(clickAndCheckPrevented(within(pages).getByRole('link', { name: '다음' }))).toBe(true);
    await waitFor(() => {
      expect(listCalls(api).at(-1)?.page).toBe('6');
    });
    expect(document.activeElement).toBe(screen.getByRole('region', { name: '내 기록 목록' }));
  });

  it('허용 밖 쿼리는 기본값으로 보고, filter 는 무시한다', async () => {
    const api = mockMine();
    renderRoute('/my-page/records?page=-3&sort=oldest&filter=all');
    await screen.findByText('소금꽃');
    expect(listCalls(api)).toEqual([{ page: '0', size: '20', sort: 'latest', filter: 'mine' }]);
  });

  it('마지막 페이지를 넘으면 이 화면의 마지막·첫 페이지로 가는 링크를 준다', async () => {
    mockMine(() => jsonResponse(recordPage([], { page: 99, totalElements: 45, totalPages: 3, first: false })));
    renderRoute('/my-page/records?page=99');
    expect((await screen.findByRole('link', { name: '마지막 페이지로' })).getAttribute('href')).toBe('/my-page/records?page=2');
    expect(screen.getByRole('link', { name: '첫 페이지로' }).getAttribute('href')).toBe('/my-page/records');
  });

  it('비었으면 서버 렌더링 화면과 같은 문구와 작성 링크를 둔다', async () => {
    mockMine(() => jsonResponse(recordPage([], { totalPages: 0 })));
    renderRoute('/my-page/records');
    expect(await screen.findByRole('heading', { name: '아직 기록된 감상평이 없어요' })).toBeTruthy();
    expect(screen.getByRole('link', { name: '첫 감상평 등록하기' }).getAttribute('href')).toBe('/records/new');
  });

  it('불러오는 중임을 알리고, 실패하면 탭을 둔 채 다시 시도하게 한다', async () => {
    let fail = true;
    mockMine(() => (fail ? problemResponse(500, 'INTERNAL_ERROR') : jsonResponse(recordPage(records))));
    renderRoute('/my-page/records');
    await waitFor(() => {
      expect(screen.getAllByRole('status').map((region) => region.textContent)).toContain('감상평을 불러오는 중이에요');
    });
    expect(await screen.findByRole('heading', { name: '감상평을 불러오지 못했어요' })).toBeTruthy();
    expect(screen.getByRole('navigation', { name: '마이페이지' })).toBeTruthy();
    fail = false;
    fireEvent.click(screen.getByRole('button', { name: '다시 시도' }));
    expect(await screen.findByText('소금꽃')).toBeTruthy();
  });
});

describe('상세에서 온 목록으로 돌아가기', () => {
  it.each([
    ['/my-page/records?page=1&sort=rating', '내 기록 목록'],
    ['/records?page=1&sort=rating&filter=mine', '감상평 목록'],
  ])('%s 에서 상세로 갔다가 같은 조건으로 돌아온다', async (from, region) => {
    mockMine(manyPages);
    const { router } = renderRoute(from);
    await screen.findByText('소금꽃');
    const stub = within(screen.getByRole('region', { name: region })).getAllByRole('link')[0];
    if (!stub) throw new Error('스텁이 없습니다');
    expect(clickAndCheckPrevented(stub)).toBe(true);
    const back = await screen.findByRole('link', { name: '목록으로' });
    expect(router.state.location.pathname).toBe('/records/1');
    expect(back.getAttribute('href')).toBe(from);
  });

  it.each([
    ['/my-page/records?page=1&sort=rating', '내 기록 목록'],
    ['/records?page=1&sort=rating&filter=mine', '감상평 목록'],
  ])('%s 에서 간 상세에서 삭제하면 같은 조건으로 돌아와 안내를 보이고, 통계 캐시를 낡은 것으로 표시한다', async (from, region) => {
    mockMine(manyPages);
    const { router, queryClient } = renderRoute(from);
    queryClient.setQueryData(getGetMyStatsQueryKey(), myStatsFixture);
    await screen.findByText('소금꽃');
    const stub = within(screen.getByRole('region', { name: region })).getAllByRole('link')[0];
    if (!stub) throw new Error('스텁이 없습니다');
    clickAndCheckPrevented(stub);
    fireEvent.click(await screen.findByRole('button', { name: '삭제' }));
    fireEvent.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: '삭제' }));

    expect(await screen.findByText('감상평을 삭제했어요', { selector: 'p *' })).toBeTruthy();
    expect(router.state.location.pathname + router.state.location.search).toBe(from);
    expect(router.state.location.state).toBeNull();
    expect(queryClient.getQueryState(getGetMyStatsQueryKey())?.isInvalidated).toBe(true);
  });

  it('수정 화면과 저장 안내를 거쳐도 돌아갈 목록을 지킨다', async () => {
    mockMine();
    const state = { listSearch: '?page=2', list: 'myRecords', recordNotice: 'updated' };
    const { router } = renderRoute({ pathname: '/records/1', state });
    const edit = await screen.findByRole('link', { name: '수정' });
    await waitFor(() => {
      expect(router.state.location.state).toEqual({ listSearch: '?page=2', list: 'myRecords' });
    });
    expect(screen.getByRole('link', { name: '목록으로' }).getAttribute('href')).toBe('/my-page/records?page=2');
    clickAndCheckPrevented(edit);
    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/records/1/edit');
    });
    expect(router.state.location.state).toEqual({ listSearch: '?page=2', list: 'myRecords' });
  });

  it.each([
    [{ list: 'https://evil.example', listSearch: '?page=1' }, '/records?page=1'],
    [{ list: '//evil.example', listSearch: '//evil.example' }, '/records'],
    [{ list: 'myRecords', listSearch: 'https://evil.example/?sort=title&filter=all' }, '/my-page/records'],
    [{ list: 'myRecords', listSearch: '?page=-1&sort=<script>' }, '/my-page/records'],
    [{ list: 'myRecords', listSearch: 3 }, '/records'],
    [{ list: ['myRecords'], listSearch: '?page=1' }, '/records?page=1'],
    [{ list: 'constructor', listSearch: '' }, '/records'],
    ['myRecords', '/records'],
  ])('조작된 history state %j 는 정해진 두 목록 중 하나로만 간다', async (state, href) => {
    mockMine();
    renderRoute({ pathname: '/records/1', state });
    expect((await screen.findByRole('link', { name: '목록으로' })).getAttribute('href')).toBe(href);
  });

  it('삭제 안내는 조건을 바꾸면 거둔다', async () => {
    mockMine();
    const { router } = renderRoute({ pathname: '/my-page/records', state: { recordNotice: 'deleted' } });
    expect(await screen.findByText('감상평을 삭제했어요', { selector: 'p *' })).toBeTruthy();
    await act(() => router.navigate('/my-page/records?sort=title'));
    await waitFor(() => {
      expect(screen.queryByText('감상평을 삭제했어요')).toBeNull();
    });
  });
});
