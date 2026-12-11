import { fireEvent, screen, waitFor, within } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { externalErrorProblem, searchResultsFixture, unavailableProblem } from '../../test/fixtures';
import { jsonResponse, mockAuthApi, problemResponse } from '../../test/mockApi';
import { renderRoute } from '../../test/renderRoute';

const SEARCH = 'GET /api/search';

/** 검색 API 호출의 q 값들. */
function searchQueries(calls: { key: string }[], urls: string[]): string[] {
  return calls
    .map((call, index) => ({ call, url: urls[index] ?? '' }))
    .filter(({ call }) => call.key === SEARCH)
    .map(({ url }) => new URL(url, 'http://localhost').searchParams.get('q') ?? '');
}

function urlsOf(api: ReturnType<typeof mockAuthApi>): string[] {
  return api.fetchMock.mock.calls.map(([input]) => (input instanceof Request ? input.url : input.toString()));
}

describe('SearchPage', () => {
  it('검색어가 없으면 API 를 부르지 않고 입력란만 둔다', async () => {
    const api = mockAuthApi();
    renderRoute('/search');

    expect(await screen.findByRole('heading', { level: 1, name: '검색' })).toBeTruthy();
    expect(screen.getByRole('searchbox', { name: '검색어' })).toBeTruthy();
    expect(api.keys()).not.toContain(SEARCH);
  });

  it('200: 앞뒤 공백을 지운 검색어로 찾고, 영화·TV·인물을 각 상세로 링크한다', async () => {
    const api = mockAuthApi({ routes: { [SEARCH]: () => jsonResponse(searchResultsFixture) } });
    renderRoute('/search?q=%20%EA%B2%A8%EC%9A%B8%20');

    // 제목은 불러오는 동안에도 보이므로 결과 영역이 나올 때까지 기다린다.
    const results = await screen.findByRole('region', { name: '“겨울” 검색 결과' });
    expect(searchQueries(api.calls, urlsOf(api))).toEqual(['겨울']);
    expect(screen.getByRole<HTMLInputElement>('searchbox', { name: '검색어' }).value).toBe('겨울');

    expect(within(results).getByText('3')).toBeTruthy();
    const links = within(results).getAllByRole('link');
    expect(links.map((link) => link.getAttribute('href'))).toEqual(['/movie/9300001', '/tv/9300101', '/person/9000001']);
    expect(within(links[0] as HTMLElement).getByText('2025')).toBeTruthy();
    expect(within(links[2] as HTMLElement).getByText('인물')).toBeTruthy();
  });

  it('결과가 없으면 검색어와 함께 안내한다', async () => {
    mockAuthApi({ routes: { [SEARCH]: () => jsonResponse([]) } });
    renderRoute('/search?q=zzz');

    expect(await screen.findByText(/“zzz”에 대한 검색 결과가 없어요/)).toBeTruthy();
  });

  it('검색 결과를 누르면 라우터로 상세 화면에 간다', async () => {
    mockAuthApi({ routes: { [SEARCH]: () => jsonResponse(searchResultsFixture) } });
    const { router } = renderRoute('/search?q=겨울');

    fireEvent.click(await screen.findByRole('link', { name: /겨울의 영사기사/ }));
    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/movie/9300001');
    });
  });

  it('폼으로 다시 검색하면 주소가 바뀌고 새 검색어로 찾는다', async () => {
    const api = mockAuthApi({ routes: { [SEARCH]: () => jsonResponse([]) } });
    const { router } = renderRoute('/search?q=first');
    await screen.findByText(/“first”에 대한 검색 결과가 없어요/);

    const input = screen.getByRole('searchbox', { name: '검색어' });
    fireEvent.change(input, { target: { value: '  두 번째 & 검색 ' } });
    fireEvent.submit(within(screen.getByRole('main')).getByRole('search'));

    await screen.findByText(/“두 번째 & 검색”에 대한 검색 결과가 없어요/);
    expect(new URLSearchParams(router.state.location.search).get('q')).toBe('두 번째 & 검색');
    expect(searchQueries(api.calls, urlsOf(api))).toEqual(['first', '두 번째 & 검색']);
  });

  it('503: 빈 결과로 숨기지 않고 장애를 안내한다', async () => {
    mockAuthApi({
      routes: {
        [SEARCH]: () =>
          new Response(JSON.stringify(unavailableProblem), {
            status: 503,
            headers: { 'content-type': 'application/problem+json' },
          }),
      },
    });
    renderRoute('/search?q=겨울');

    expect(await screen.findByRole('heading', { level: 1, name: '검색 결과를 잠시 불러올 수 없어요' })).toBeTruthy();
    expect(screen.getByRole('button', { name: '다시 시도' })).toBeTruthy();
  });

  it('502: 서버 문구로 안내하고 다시 시도할 수 있다', async () => {
    const api = mockAuthApi({
      routes: { [SEARCH]: () => problemResponse(502, 'EXTERNAL_ERROR', { detail: externalErrorProblem.detail }) },
    });
    renderRoute('/search?q=겨울');

    expect(await screen.findByRole('heading', { level: 1, name: '검색 결과를 불러오지 못했어요' })).toBeTruthy();
    expect(screen.getByText(externalErrorProblem.detail ?? '')).toBeTruthy();
    expect(screen.getByRole('button', { name: '다시 시도' })).toBeTruthy();
    await waitFor(() => {
      expect(api.keys().filter((key) => key === SEARCH)).toHaveLength(1);
    });
  });

  it('네트워크 오류: 연결을 확인하라고 안내한다', async () => {
    mockAuthApi({ routes: { [SEARCH]: () => Promise.reject(new TypeError('Failed to fetch')) } });
    renderRoute('/search?q=겨울');

    expect(
      await screen.findByRole('heading', { level: 1, name: '검색 결과를 불러오지 못했어요' }, { timeout: 3000 }),
    ).toBeTruthy();
    expect(screen.getByText(/네트워크에 연결되어 있는지 확인/)).toBeTruthy();
  });

  it('헤더 검색과 검색 페이지 폼은 이름으로 구분된다', async () => {
    mockAuthApi();
    renderRoute('/search');

    expect(await screen.findByRole('search', { name: '검색 페이지' })).toBeTruthy();
    expect(screen.getByRole('search', { name: '사이트 검색' })).toBeTruthy();
  });

  it('100자를 넘는 검색어는 보내지 않고 안내한다', async () => {
    const api = mockAuthApi();
    renderRoute(`/search?q=${'가'.repeat(101)}`);

    expect(await screen.findByRole('heading', { level: 1, name: '검색어가 너무 길어요' })).toBeTruthy();
    expect(api.keys()).not.toContain(SEARCH);
  });
});
