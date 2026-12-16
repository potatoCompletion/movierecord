import { act, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import {
  bookingLinksFixture,
  movieFixture,
  movieRatingsFixture,
  notFoundProblem,
  unavailableProblem,
} from '../../test/fixtures';
import { jsonResponse, mockAuthApi, problemResponse, userFixture, type Route } from '../../test/mockApi';
import { clickAndCheckPrevented } from '../../test/clickLink';
import { renderRoute } from '../../test/renderRoute';

const ID = movieFixture.movie.id;
const PATH = `/movie/${String(ID)}`;
const DETAIL = `GET /api/movies/${String(ID)}`;
const BOOKING = `GET /api/movies/${String(ID)}/booking-links`;
const RATINGS = `GET /api/movies/${String(ID)}/ratings`;

function externalBadges(): (string | null)[] {
  const external = screen.getByRole('list', { name: '외부 평점' });
  return within(external)
    .getAllByRole('listitem')
    .map((item) => item.textContent);
}

/** 테스트가 정할 때까지 응답하지 않는 경로. 예매 링크가 상세보다 늦게 오는 상황을 만든다. */
function deferred() {
  let resolve: (response: Response) => void = () => undefined;
  const promise = new Promise<Response>((r) => {
    resolve = r;
  });
  const route: Route = () => promise;
  return { route, resolve };
}

describe('MoviePage', () => {
  it('200: 영화 정보, 평점, 감상평을 보여 주고 예매 버튼은 따로 늦게 나타난다', async () => {
    const booking = deferred();
    const api = mockAuthApi({
      routes: {
        [DETAIL]: () => jsonResponse(movieFixture),
        [RATINGS]: () => jsonResponse(movieRatingsFixture),
        [BOOKING]: booking.route,
      },
    });
    renderRoute(PATH);

    expect(screen.getByRole('status').textContent).toContain('불러오는 중');
    await waitFor(() => {
      expect(document.title).toBe('불러오는 중 — 무라벨');
    });
    expect(await screen.findByRole('heading', { level: 1, name: '겨울의 영사기사' })).toBeTruthy();
    await waitFor(() => {
      expect(document.title).toBe('겨울의 영사기사 — 무라벨');
    });
    // 정상 상세는 색인 대상이다.
    expect(document.querySelector('meta[name="robots"]')).toBeNull();

    // 히어로
    expect(screen.getByText('The Winter Projectionist')).toBeTruthy();
    expect(screen.getByText('마지막 필름이 돌아가는 밤')).toBeTruthy();
    expect(screen.getByRole('img', { name: '겨울의 영사기사 포스터' }).getAttribute('src')).toBe(
      movieFixture.movie.posterUrl,
    );
    expect(screen.getByText('영화')).toBeTruthy();
    expect(screen.getByText('2025년 11월 20일')).toBeTruthy();
    expect(screen.getByText('118분')).toBeTruthy();
    expect(screen.getByText('드라마, 가족')).toBeTruthy();
    expect(screen.getByText(/관객은 단 한 명이다/)).toBeTruthy();

    // 평점: 무라벨(소수 한 자리) + 외부 평점(TMDB 참여 수는 천 단위 구분, 그 뒤에 따로 받은 OMDb 평점)
    expect(screen.getByText('4.3')).toBeTruthy();
    expect(screen.getByText('(2명)')).toBeTruthy();
    await waitFor(() => {
      expect(externalBadges()).toEqual(['TMDB7.8/10(1,234)', 'IMDb7.5/10', '로튼 토마토91%']);
    });

    // 감상평: 기록 상세(SPA)로 가는 링크
    const records = screen.getByRole('region', { name: '감상평 (2)' });
    const recordLinks = within(records).getAllByRole('link');
    expect(recordLinks.map((link) => link.getAttribute('href'))).toEqual(['/records/9400001', '/records/9400002']);
    expect(within(records).getByText('2025.12.01')).toBeTruthy();
    expect(within(records).getByText('필름 냄새가 나는 영화')).toBeTruthy();

    // 상세는 그려졌지만 예매 링크는 아직: 버튼 대신 자리만 잡혀 있다.
    expect(screen.queryByRole('button', { name: /예매하기/ })).toBeNull();
    expect(document.querySelector('[aria-busy="true"]')?.textContent).toContain('예매 정보를 확인하는 중');
    expect(api.keys()).toContain(BOOKING);

    booking.resolve(jsonResponse(bookingLinksFixture));
    const trigger = await screen.findByRole('button', { name: /예매하기/ });
    expect(trigger.getAttribute('aria-expanded')).toBe('false');
    expect(document.querySelector('[aria-busy="true"]')).toBeNull();

    const firstRecord = recordLinks[0];
    if (!firstRecord) throw new Error('감상평 링크가 없습니다');
    expect(clickAndCheckPrevented(firstRecord)).toBe(true);
  });

  it('OMDb 평점이 늦어도 본문을 먼저 그리고, 평점 자리만 불러오는 중으로 잡아 둔다', async () => {
    const ratings = deferred();
    const api = mockAuthApi({
      routes: {
        [DETAIL]: () => jsonResponse(movieFixture),
        [RATINGS]: ratings.route,
        [BOOKING]: () => jsonResponse([]),
      },
    });
    renderRoute(PATH);

    expect(await screen.findByRole('heading', { level: 1, name: '겨울의 영사기사' })).toBeTruthy();
    expect(screen.getByText(/관객은 단 한 명이다/)).toBeTruthy();
    expect(screen.getByRole('region', { name: '감상평 (2)' })).toBeTruthy();
    // 본문과 평점은 같이 요청한다(평점이 본문을 기다리지 않는다).
    expect(api.keys()).toContain(RATINGS);

    // TMDB 평점(본문)은 바로, OMDb 자리는 불러오는 중.
    const external = screen.getByRole('list', { name: '외부 평점' });
    expect(external.getAttribute('aria-busy')).toBe('true');
    expect(externalBadges()).toEqual(['TMDB7.8/10(1,234)', '외부 평점을 불러오는 중이에요']);

    ratings.resolve(jsonResponse(movieRatingsFixture));
    await waitFor(() => {
      expect(externalBadges()).toEqual(['TMDB7.8/10(1,234)', 'IMDb7.5/10', '로튼 토마토91%']);
    });
    expect(screen.getByRole('list', { name: '외부 평점' }).getAttribute('aria-busy')).toBeNull();
    expect(api.keys().filter((key) => key === RATINGS)).toHaveLength(1);
  });

  it('OMDb 평점이 빈 목록(OMDb 장애·시간 초과 포함)이면 TMDB 평점만 남기고 자리를 접는다', async () => {
    mockAuthApi({
      routes: {
        [DETAIL]: () => jsonResponse(movieFixture),
        [RATINGS]: () => jsonResponse([]),
        [BOOKING]: () => jsonResponse([]),
      },
    });
    renderRoute(PATH);

    await screen.findByRole('heading', { level: 1, name: '겨울의 영사기사' });
    await waitFor(() => {
      expect(externalBadges()).toEqual(['TMDB7.8/10(1,234)']);
    });
    expect(screen.getByRole('list', { name: '외부 평점' }).getAttribute('aria-busy')).toBeNull();
  });

  it('OMDb 평점 요청이 실패해도 상세는 그대로이고 평점 자리만 접는다(다시 보내지 않는다)', async () => {
    const api = mockAuthApi({
      routes: {
        [DETAIL]: () => jsonResponse(movieFixture),
        [RATINGS]: () => problemResponse(500, 'INTERNAL_ERROR'),
        [BOOKING]: () => jsonResponse([]),
      },
    });
    renderRoute(PATH);

    await screen.findByRole('heading', { level: 1, name: '겨울의 영사기사' });
    await waitFor(() => {
      expect(externalBadges()).toEqual(['TMDB7.8/10(1,234)']);
    });
    expect(screen.queryByRole('alert')).toBeNull();
    expect(screen.queryByText('외부 평점을 불러오는 중이에요')).toBeNull();
    expect(api.keys().filter((key) => key === RATINGS)).toHaveLength(1);
  });

  it('TMDB 평점도 OMDb 평점도 없으면 외부 평점 줄을 그리지 않는다', async () => {
    mockAuthApi({
      routes: {
        [DETAIL]: () => jsonResponse({ ...movieFixture, ratings: [] }),
        [RATINGS]: () => jsonResponse([]),
        [BOOKING]: () => jsonResponse([]),
      },
    });
    renderRoute(PATH);

    await screen.findByRole('heading', { level: 1, name: '겨울의 영사기사' });
    await waitFor(() => {
      expect(screen.queryByRole('list', { name: '외부 평점' })).toBeNull();
    });
  });

  it('예매 메뉴: 열면 새 탭 링크 4줄, Esc 로 닫고 버튼으로 포커스를 돌린다', async () => {
    mockAuthApi({
      routes: { [DETAIL]: () => jsonResponse(movieFixture), [BOOKING]: () => jsonResponse(bookingLinksFixture) },
    });
    renderRoute(PATH);

    const trigger = await screen.findByRole('button', { name: /예매하기/ });
    fireEvent.click(trigger);
    expect(trigger.getAttribute('aria-expanded')).toBe('true');

    const list = screen.getByRole('list', { name: '예매할 영화관' });
    const links = within(list).getAllByRole('link');
    expect(links).toHaveLength(4);
    for (const [index, link] of links.entries()) {
      expect(link.getAttribute('href')).toBe(bookingLinksFixture[index]?.url);
      expect(link.getAttribute('target')).toBe('_blank');
      expect(link.getAttribute('rel')).toBe('noopener noreferrer');
      expect(link.textContent).toContain('(새 탭에서 열림)');
    }
    expect(links[1]?.textContent).toContain('이 영화로 바로 예매');
    expect(links[0]?.textContent).toContain('예매 페이지에서 선택');
    expect(links[3]?.textContent).toContain('네이버에서 상영관 찾기');

    fireEvent.keyDown(document, { key: 'Escape' });
    expect(trigger.getAttribute('aria-expanded')).toBe('false');
    expect(document.activeElement).toBe(trigger);

    // 바깥을 누르면 닫힌다.
    fireEvent.click(trigger);
    fireEvent.pointerDown(document.body);
    expect(trigger.getAttribute('aria-expanded')).toBe('false');
  });

  it('예매 메뉴: 포커스가 메뉴 밖으로 나가면 닫고, relatedTarget 이 없는 blur(Safari 클릭)는 무시한다', async () => {
    mockAuthApi({
      routes: { [DETAIL]: () => jsonResponse(movieFixture), [BOOKING]: () => jsonResponse(bookingLinksFixture) },
    });
    renderRoute(PATH);

    const trigger = await screen.findByRole('button', { name: /예매하기/ });
    fireEvent.click(trigger);
    const firstLink = within(screen.getByRole('list', { name: '예매할 영화관' })).getAllByRole('link')[0];
    if (!firstLink) throw new Error('예매 링크가 없습니다');

    // Safari 는 링크를 눌러도 포커스를 주지 않아 relatedTarget 이 null 이다. 여기서 닫으면 링크를 누를 수 없다.
    fireEvent.blur(trigger, { relatedTarget: null });
    expect(trigger.getAttribute('aria-expanded')).toBe('true');

    // 메뉴 안에서 포커스가 옮겨 가면 그대로 둔다.
    fireEvent.blur(trigger, { relatedTarget: firstLink });
    expect(trigger.getAttribute('aria-expanded')).toBe('true');

    // Tab 등으로 메뉴 밖 요소에 포커스가 가면 닫는다.
    const outside = screen.getByRole('link', { name: '감상평 남기기' });
    fireEvent.blur(firstLink, { relatedTarget: outside });
    expect(trigger.getAttribute('aria-expanded')).toBe('false');
  });

  it('SPA 안에서 다른 영화로 가면 이전 영화의 정보·열린 예매 메뉴가 남지 않는다', async () => {
    const otherId = 9_300_002;
    const other = deferred();
    const otherBooking = deferred();
    mockAuthApi({
      routes: {
        [DETAIL]: () => jsonResponse(movieFixture),
        [BOOKING]: () => jsonResponse(bookingLinksFixture),
        [`GET /api/movies/${String(otherId)}`]: other.route,
        [`GET /api/movies/${String(otherId)}/booking-links`]: otherBooking.route,
      },
    });
    const { router } = renderRoute(PATH);

    const trigger = await screen.findByRole('button', { name: /예매하기/ });
    fireEvent.click(trigger);
    expect(screen.getByRole('list', { name: '예매할 영화관' })).toBeTruthy();

    await act(async () => {
      await router.navigate(`/movie/${String(otherId)}`);
    });

    // 새 영화를 받는 동안: 이전 제목·예매 메뉴 없이 불러오는 중 표시만.
    expect(screen.getByRole('status').textContent).toContain('불러오는 중');
    expect(screen.queryByRole('heading', { level: 1, name: '겨울의 영사기사' })).toBeNull();
    expect(screen.queryByRole('button', { name: /예매하기/ })).toBeNull();
    expect(screen.queryByRole('list', { name: '예매할 영화관' })).toBeNull();

    other.resolve(
      jsonResponse({ ...movieFixture, movie: { ...movieFixture.movie, id: otherId, title: '봄의 영사기사' } }),
    );
    expect(await screen.findByRole('heading', { level: 1, name: '봄의 영사기사' })).toBeTruthy();
    // 새 영화의 예매 링크는 아직 오지 않았다. 이전 영화의 버튼이 남아 있지 않다.
    expect(screen.queryByRole('button', { name: /예매하기/ })).toBeNull();

    otherBooking.resolve(jsonResponse(bookingLinksFixture));
    const newTrigger = await screen.findByRole('button', { name: /예매하기/ });
    expect(newTrigger.getAttribute('aria-expanded')).toBe('false');
  });

  it('예매 링크가 빈 목록이면(예매 불가·영화관 목록 장애) 버튼을 그리지 않는다', async () => {
    mockAuthApi({ routes: { [DETAIL]: () => jsonResponse(movieFixture), [BOOKING]: () => jsonResponse([]) } });
    renderRoute(PATH);

    await screen.findByRole('heading', { level: 1, name: '겨울의 영사기사' });
    await waitFor(() => {
      expect(document.querySelector('[aria-busy="true"]')).toBeNull();
    });
    expect(screen.queryByRole('button', { name: /예매하기/ })).toBeNull();
  });

  it('예매 링크 요청이 실패해도 상세는 그대로이고 버튼만 없다(다시 보내지 않는다)', async () => {
    const api = mockAuthApi({
      routes: {
        [DETAIL]: () => jsonResponse(movieFixture),
        [BOOKING]: () => problemResponse(500, 'INTERNAL_ERROR'),
      },
    });
    renderRoute(PATH);

    await screen.findByRole('heading', { level: 1, name: '겨울의 영사기사' });
    await waitFor(() => {
      expect(document.querySelector('[aria-busy="true"]')).toBeNull();
    });
    expect(screen.queryByRole('button', { name: /예매하기/ })).toBeNull();
    expect(screen.queryByRole('alert')).toBeNull();
    expect(api.keys().filter((key) => key === BOOKING)).toHaveLength(1);
  });

  it('https 가 아닌 예매 주소는 그리지 않는다', async () => {
    mockAuthApi({
      routes: {
        [DETAIL]: () => jsonResponse(movieFixture),
        [BOOKING]: () =>
          jsonResponse([
            { cinema: 'CGV', url: 'https://cgv.co.kr/cnm/movieBook/movie', kind: 'MAIN' },
            { cinema: '이상한 링크', url: 'javascript:alert(1)', kind: 'MAIN' },
            { cinema: '평문', url: 'http://example.com/', kind: 'SEARCH' },
          ]),
      },
    });
    renderRoute(PATH);

    fireEvent.click(await screen.findByRole('button', { name: /예매하기/ }));
    const links = within(screen.getByRole('list', { name: '예매할 영화관' })).getAllByRole('link');
    expect(links.map((link) => link.textContent)).toEqual([expect.stringContaining('CGV')]);
  });

  it('비로그인: 감상평 남기기는 로그인 화면으로, 로그인 뒤 이 영화로 돌아온다', async () => {
    mockAuthApi({ routes: { [DETAIL]: () => jsonResponse(movieFixture), [BOOKING]: () => jsonResponse([]) } });
    renderRoute(PATH);

    await screen.findByRole('heading', { level: 1, name: '겨울의 영사기사' });
    await waitFor(() => {
      expect(screen.getByRole('link', { name: '감상평 남기기' }).getAttribute('href')).toBe(
        '/auth/login?next=%2Fmovie%2F9300001',
      );
    });
  });

  it('로그인: 감상평 남기기는 기록 작성 화면으로 작품 정보를 넘긴다(라우터 이동)', async () => {
    mockAuthApi({
      user: userFixture,
      routes: { [DETAIL]: () => jsonResponse(movieFixture), [BOOKING]: () => jsonResponse([]) },
    });
    renderRoute(PATH);

    await screen.findByRole('heading', { level: 1, name: '겨울의 영사기사' });
    await screen.findByRole('button', { name: '로그아웃' });
    const link = screen.getByRole('link', { name: '감상평 남기기' });
    const url = new URL(link.getAttribute('href') ?? '', 'http://localhost');
    expect(url.pathname).toBe('/records/new');
    expect(Object.fromEntries(url.searchParams)).toEqual({
      tmdbId: '9300001',
      mediaType: 'movie',
      title: '겨울의 영사기사',
      posterPath: '/fixture-movie.jpg',
    });
    expect(clickAndCheckPrevented(link)).toBe(true);
  });

  it('감상평이 없으면 평점 자리에 빈 표시와 첫 감상평 안내를 둔다', async () => {
    mockAuthApi({
      routes: {
        [DETAIL]: () =>
          jsonResponse({ ...movieFixture, murabel: { averageRating: null, recordCount: 0 }, records: [], ratings: [] }),
        [RATINGS]: () => jsonResponse([]),
        [BOOKING]: () => jsonResponse([]),
      },
    });
    renderRoute(PATH);

    await screen.findByRole('heading', { level: 1, name: '겨울의 영사기사' });
    expect(screen.getByText('아직 평점이 없어요')).toBeTruthy();
    expect(screen.getByText('(0명)')).toBeTruthy();
    expect(screen.getByText(/첫 번째 감상평을 남겨 보세요/)).toBeTruthy();
    await waitFor(() => {
      expect(screen.queryByRole('list', { name: '외부 평점' })).toBeNull();
    });
  });

  it('404: CONTENT_NOT_FOUND 면 찾을 수 없다고 안내하고 예매 링크는 남지 않는다', async () => {
    const api = mockAuthApi({
      routes: {
        [DETAIL]: () => problemResponse(404, 'CONTENT_NOT_FOUND', { detail: notFoundProblem.detail }),
        [BOOKING]: () => jsonResponse([]),
      },
    });
    renderRoute(PATH);

    expect(await screen.findByRole('heading', { level: 1, name: '영화를 찾을 수 없어요' })).toBeTruthy();
    expect(screen.getByRole('link', { name: '검색하러 가기' }).getAttribute('href')).toBe('/search');
    // SPA 는 없는 작품도 HTTP 200 으로 준다. 검색 엔진이 이 화면을 색인하지 않게 한다.
    expect(document.querySelector('meta[name="robots"]')?.getAttribute('content')).toBe('noindex');
    expect(screen.queryByRole('button', { name: '다시 시도' })).toBeNull();
    expect(api.keys()).not.toContain(BOOKING);
  });

  it('404 화면의 검색하러 가기는 라우터로 검색 화면에 간다(페이지를 다시 받지 않는다)', async () => {
    mockAuthApi({
      routes: { [DETAIL]: () => problemResponse(404, 'CONTENT_NOT_FOUND', { detail: notFoundProblem.detail }) },
    });
    const { router } = renderRoute(PATH);
    const search = await screen.findByRole('link', { name: '검색하러 가기' });
    expect(clickAndCheckPrevented(search)).toBe(true);
    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/search');
    });
  });

  it('503: Retry-After 를 안내하고 자동으로 다시 보내지 않는다', async () => {
    const api = mockAuthApi({
      routes: {
        [DETAIL]: () =>
          new Response(JSON.stringify(unavailableProblem), {
            status: 503,
            headers: { 'content-type': 'application/problem+json', 'retry-after': '10' },
          }),
      },
    });
    renderRoute(PATH);

    expect(await screen.findByRole('heading', { level: 1, name: '영화 정보를 잠시 불러올 수 없어요' })).toBeTruthy();
    expect(screen.getByText(/10초 뒤에 다시 시도해 주세요/)).toBeTruthy();
    expect(screen.getByRole('button', { name: '다시 시도' })).toBeTruthy();
    expect(document.querySelector('meta[name="robots"]')?.getAttribute('content')).toBe('noindex');
    expect(api.keys().filter((key) => key === DETAIL)).toHaveLength(1);
  });

  it('앞자리 0 이 붙은 ID 는 서버 렌더링 경로처럼 같은 영화로 본다', async () => {
    mockAuthApi({ routes: { [DETAIL]: () => jsonResponse(movieFixture), [BOOKING]: () => jsonResponse([]) } });
    renderRoute(`/movie/0${String(ID)}`);

    expect(await screen.findByRole('heading', { level: 1, name: '겨울의 영사기사' })).toBeTruthy();
  });

  it.each(['abc', '0', '00', '2147483648', '12abc'])('잘못된 ID(%s)는 API 를 부르지 않고 찾을 수 없음', async (rawId) => {
    const api = mockAuthApi();
    renderRoute(`/movie/${rawId}`);

    expect(await screen.findByRole('heading', { level: 1, name: '영화를 찾을 수 없어요' })).toBeTruthy();
    expect(api.keys().some((key) => key.startsWith('GET /api/movies'))).toBe(false);
  });
});
