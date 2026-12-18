import { act, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi, type MockInstance } from 'vitest';
import type { HomeNowPlayingMovie } from '../../api/generated/model';
import {
  homeBoxOfficeFixture,
  homeRecentRecordsFixture,
  homeSpotlightsFixture,
  homeTopRatingsFixture,
  homeUpcomingFixture,
  movieFixture,
  movieRatingsFixture,
  tvFixture,
  tvRatingsFixture,
} from '../../test/fixtures';
import { clickAndCheckPrevented } from '../../test/clickLink';
import { jsonResponse, mockAuthApi, type Route } from '../../test/mockApi';
import { renderRoute } from '../../test/renderRoute';
import { posterTransitionName, posterTransitionState, readPosterTransition } from '../../lib/posterTransition';

/**
 * 홈 포스터 → 상세 포스터 전환(design-direction 2-8 "페이지 전환").
 * jsdom 에는 View Transitions 가 없어 움직임은 실제 브라우저에서 본다. 여기서는 이름·state·도착 쪽 포스터를 확인한다.
 */

const SHARED_ID = homeBoxOfficeFixture.items[0]?.tmdbId ?? 0;
const SHARED_W500 = 'https://image.tmdb.org/t/p/w500/fixture-bo-1.jpg';
const SHARED_W342 = 'https://image.tmdb.org/t/p/w342/fixture-bo-1.jpg';

/** 박스오피스 1위와 같은 영화가 현재 상영작에도 있다(포스터 크기만 다름). */
const nowPlayingWithShared: HomeNowPlayingMovie[] = [
  { id: SHARED_ID, title: '마지막 상영', originalTitle: 'The Last Show', posterUrl: SHARED_W500 },
  { id: 9_400_202, title: '포스터 없는 영화', originalTitle: null, posterUrl: null },
];

/** 같은 영화의 상세 응답. 포스터 파일은 홈과 같고 크기(w342)만 다르다. */
const sharedDetail = {
  ...movieFixture,
  movie: { ...movieFixture.movie, id: SHARED_ID, title: '마지막 상영', posterPath: '/fixture-bo-1.jpg', posterUrl: SHARED_W342 },
};

/** 테스트가 정할 때까지 응답하지 않는 경로. 상세 데이터가 캐시에 없어 늦게 오는 상황을 만든다. */
function deferred() {
  let resolve: (response: Response) => void = () => undefined;
  const promise = new Promise<Response>((r) => {
    resolve = r;
  });
  const route: Route = () => promise;
  return { route, resolve };
}

function homeAndDetailRoutes(detail: Route, id = SHARED_ID): Record<string, Route> {
  return {
    'GET /api/home/spotlights': () => jsonResponse(homeSpotlightsFixture),
    'GET /api/home/box-office': () => jsonResponse(homeBoxOfficeFixture),
    'GET /api/home/now-playing': () => jsonResponse(nowPlayingWithShared),
    'GET /api/home/upcoming': () => jsonResponse(homeUpcomingFixture),
    'GET /api/home/top-ratings': () => jsonResponse(homeTopRatingsFixture),
    'GET /api/home/recent-records': () => jsonResponse(homeRecentRecordsFixture),
    [`GET /api/movies/${String(id)}`]: detail,
    [`GET /api/movies/${String(id)}/ratings`]: () => jsonResponse(movieRatingsFixture),
    [`GET /api/movies/${String(id)}/booking-links`]: () => jsonResponse([]),
  };
}

function railLink(region: string, name: RegExp): HTMLElement {
  return within(screen.getByRole('region', { name: region })).getByRole('link', { name });
}

function stubReducedMotion(reduce: boolean) {
  vi.stubGlobal(
    'matchMedia',
    vi.fn((query: string) => ({
      matches: reduce && query.includes('prefers-reduced-motion'),
      media: query,
      addEventListener: vi.fn(),
      removeEventListener: vi.fn(),
    })),
  );
}

/** 불러오는 중 화면(스켈레톤)의 포스터 이미지. 없으면 null. */
function skeletonPoster(): HTMLImageElement | null {
  const busy = document.querySelector('[aria-busy="true"]');
  return busy?.querySelector('img') ?? null;
}

let consoleError: MockInstance<typeof console.error>;

beforeEach(() => {
  consoleError = vi.spyOn(console, 'error');
});

afterEach(() => {
  // React 는 같은 이름의 <ViewTransition> 이 동시에 있으면 개발 모드에서 console.error 로 알린다.
  const duplicate = consoleError.mock.calls.some((args) => args.some((arg) => String(arg).includes('same name')));
  expect(duplicate).toBe(false);
});

describe('홈 포스터 → 상세 포스터 전환', () => {
  it('같은 영화가 두 목록에 있어도 이름이 겹치지 않고, 누른 목록의 이름과 포스터를 state 로 넘긴다', async () => {
    const detail = deferred();
    mockAuthApi({ routes: homeAndDetailRoutes(detail.route) });
    const { router } = renderRoute('/');

    const boxOfficeLink = await screen.findByRole('link', { name: /^1위 마지막 상영/ });
    const nowPlayingLink = await waitFor(() => railLink('현재 상영작', /^마지막 상영/));
    expect(boxOfficeLink.getAttribute('href')).toBe(nowPlayingLink.getAttribute('href'));

    expect(clickAndCheckPrevented(nowPlayingLink)).toBe(true);
    await waitFor(() => {
      expect(router.state.location.pathname).toBe(`/movie/${String(SHARED_ID)}`);
    });

    const carried = readPosterTransition(router.state.location.state);
    expect(carried?.posterUrl).toBe(SHARED_W500);
    expect(carried?.name).toMatch(/^poster-now-playing-/);

    // 상세 데이터가 아직 없어도 스켈레톤 자리에 누른 포스터를 바로 그린다(같은 전환 안에서 짝이 되게).
    expect(screen.getByRole('status').textContent).toContain('불러오는 중');
    expect(skeletonPoster()?.getAttribute('src')).toBe(SHARED_W500);
  });

  it('스켈레톤이 실제 화면으로 바뀔 때 포스터는 같은 이미지(같은 URL)로 이어진다', async () => {
    const detail = deferred();
    mockAuthApi({ routes: homeAndDetailRoutes(detail.route) });
    const { router } = renderRoute('/');

    clickAndCheckPrevented(await waitFor(() => railLink('현재 상영작', /^마지막 상영/)));
    await waitFor(() => {
      expect(skeletonPoster()?.getAttribute('src')).toBe(SHARED_W500);
    });

    await act(async () => {
      detail.resolve(jsonResponse(sharedDetail));
      await Promise.resolve();
    });
    const poster = await screen.findByRole('img', { name: '마지막 상영 포스터' });
    // 홈(w500)과 상세(w342)는 크기가 다르지만 같은 파일이므로, 이미 받은 홈 포스터를 계속 써 다시 받거나 깜빡이지 않게 한다.
    expect(poster.getAttribute('src')).toBe(SHARED_W500);
    expect(screen.queryByRole('status')).toBeNull();
    expect(router.state.location.pathname).toBe(`/movie/${String(SHARED_ID)}`);
  });

  it('박스오피스에서 누르면 박스오피스 이름을 넘긴다', async () => {
    mockAuthApi({ routes: homeAndDetailRoutes(deferred().route) });
    const { router } = renderRoute('/');

    clickAndCheckPrevented(await screen.findByRole('link', { name: /^1위 마지막 상영/ }));
    await waitFor(() => {
      expect(readPosterTransition(router.state.location.state)?.name).toMatch(/^poster-box-office-/);
    });
    expect(skeletonPoster()?.getAttribute('src')).toBe(homeBoxOfficeFixture.items[0]?.posterUrl);
  });

  it('포스터가 없는 작품은 state 를 넘기지 않고 지금처럼 이동한다', async () => {
    const id = 9_400_202;
    mockAuthApi({ routes: homeAndDetailRoutes(deferred().route, id) });
    const { router } = renderRoute('/');

    clickAndCheckPrevented(await waitFor(() => railLink('현재 상영작', /^포스터 없는 영화/)));
    await waitFor(() => {
      expect(router.state.location.pathname).toBe(`/movie/${String(id)}`);
    });
    expect(router.state.location.state).toBeNull();
    expect(skeletonPoster()).toBeNull();
  });

  it('움직임 줄이기를 켜면 state 를 넘기지 않는다(전환하지 않음)', async () => {
    stubReducedMotion(true);
    mockAuthApi({ routes: homeAndDetailRoutes(deferred().route) });
    const { router } = renderRoute('/');

    clickAndCheckPrevented(await waitFor(() => railLink('현재 상영작', /^마지막 상영/)));
    await waitFor(() => {
      expect(router.state.location.pathname).toBe(`/movie/${String(SHARED_ID)}`);
    });
    expect(router.state.location.state).toBeNull();
    expect(skeletonPoster()).toBeNull();
  });
});

describe('상세 화면을 state 없이 열 때', () => {
  const PATH = `/movie/${String(SHARED_ID)}`;

  it('주소로 바로 들어오면 스켈레톤은 지금처럼 포스터 없이 그리고, 상세 포스터는 API 의 URL 이다', async () => {
    const detail = deferred();
    mockAuthApi({ routes: homeAndDetailRoutes(detail.route) });
    renderRoute(PATH);

    expect(screen.getByRole('status').textContent).toContain('불러오는 중');
    expect(skeletonPoster()).toBeNull();

    await act(async () => {
      detail.resolve(jsonResponse(sharedDetail));
      await Promise.resolve();
    });
    const poster = await screen.findByRole('img', { name: '마지막 상영 포스터' });
    expect(poster.getAttribute('src')).toBe(SHARED_W342);
  });

  it.each([
    ['TMDB 가 아닌 포스터', 'https://evil.example/fixture-bo-1.jpg'],
    ['javascript: 주소', 'javascript:alert(1)'],
  ])('state 의 포스터가 안전하지 않으면 버린다: %s', async (_label, posterUrl) => {
    const detail = deferred();
    mockAuthApi({ routes: homeAndDetailRoutes(detail.route) });
    const name = posterTransitionName('now-playing', 'a', SHARED_ID);
    renderRoute({ pathname: PATH, state: posterTransitionState(name, posterUrl) });

    expect(screen.getByRole('status').textContent).toContain('불러오는 중');
    expect(skeletonPoster()).toBeNull();
    expect(document.querySelector(`img[src="${posterUrl}"]`)).toBeNull();

    await act(async () => {
      detail.resolve(jsonResponse(sharedDetail));
      await Promise.resolve();
    });
    const poster = await screen.findByRole('img', { name: '마지막 상영 포스터' });
    expect(poster.getAttribute('src')).toBe(SHARED_W342);
  });

  it('state 의 포스터가 상세 포스터와 다른 파일이면 상세 포스터를 쓴다', async () => {
    const detail = deferred();
    mockAuthApi({ routes: homeAndDetailRoutes(detail.route) });
    const name = posterTransitionName('upcoming', 'a', SHARED_ID);
    const other = 'https://image.tmdb.org/t/p/w500/other-poster.jpg';
    renderRoute({ pathname: PATH, state: posterTransitionState(name, other) });

    expect(skeletonPoster()?.getAttribute('src')).toBe(other);
    await act(async () => {
      detail.resolve(jsonResponse(sharedDetail));
      await Promise.resolve();
    });
    const poster = await screen.findByRole('img', { name: '마지막 상영 포스터' });
    expect(poster.getAttribute('src')).toBe(SHARED_W342);
  });

  it('상세에 포스터가 없는 작품이면 state 가 있어도 지금처럼 포스터 없음 표시를 그린다', async () => {
    const detail = deferred();
    mockAuthApi({ routes: homeAndDetailRoutes(detail.route) });
    const name = posterTransitionName('now-playing', 'a', SHARED_ID);
    renderRoute({ pathname: PATH, state: posterTransitionState(name, SHARED_W500) });

    await act(async () => {
      detail.resolve(jsonResponse({ ...sharedDetail, movie: { ...sharedDetail.movie, posterPath: null, posterUrl: null } }));
      await Promise.resolve();
    });
    expect(await screen.findByRole('img', { name: '마지막 상영 포스터 없음' })).toBeTruthy();
    expect(document.querySelector(`img[src="${SHARED_W500}"]`)).toBeNull();
  });
});

describe('TV 상세', () => {
  const TV_ID = tvFixture.tv.id;
  const PATH = `/tv/${String(TV_ID)}`;
  const TV_W500 = 'https://image.tmdb.org/t/p/w500/fixture-tv.jpg';
  const tvDetail = { ...tvFixture, tv: { ...tvFixture.tv, posterPath: '/fixture-tv.jpg', posterUrl: 'https://image.tmdb.org/t/p/w342/fixture-tv.jpg' } };

  function tvRoutes(detail: Route): Record<string, Route> {
    return {
      [`GET /api/tv/${String(TV_ID)}`]: detail,
      [`GET /api/tv/${String(TV_ID)}/ratings`]: () => jsonResponse(tvRatingsFixture),
    };
  }

  it('넘겨받은 포스터를 스켈레톤에 그리고, 데이터가 오면 같은 이미지로 상세를 그린다', async () => {
    const detail = deferred();
    mockAuthApi({ routes: tvRoutes(detail.route) });
    renderRoute({ pathname: PATH, state: posterTransitionState(posterTransitionName('now-playing', 'a', TV_ID), TV_W500) });

    expect(skeletonPoster()?.getAttribute('src')).toBe(TV_W500);
    await act(async () => {
      detail.resolve(jsonResponse(tvDetail));
      await Promise.resolve();
    });
    const poster = await screen.findByRole('img', { name: '등대지기들 포스터' });
    expect(poster.getAttribute('src')).toBe(TV_W500);
  });

  it('주소로 바로 들어오면 지금처럼 그린다', async () => {
    const detail = deferred();
    mockAuthApi({ routes: tvRoutes(detail.route) });
    renderRoute(PATH);

    expect(skeletonPoster()).toBeNull();
    await act(async () => {
      detail.resolve(jsonResponse(tvDetail));
      await Promise.resolve();
    });
    const poster = await screen.findByRole('img', { name: '등대지기들 포스터' });
    expect(poster.getAttribute('src')).toBe(tvDetail.tv.posterUrl);
  });
});
