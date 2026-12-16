import { act, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  homeBoxOfficeFixture,
  homeNowPlayingFixture,
  homeRecentRecordsFixture,
  homeSpotlightsFixture,
  homeTopRatingsFixture,
  homeUpcomingFixture,
  recordFixture,
  recordPage,
} from '../../test/fixtures';
import { clickAndCheckPrevented } from '../../test/clickLink';
import { jsonResponse, mockAuthApi, problemResponse, type Route } from '../../test/mockApi';
import { renderRoute } from '../../test/renderRoute';
import { getGetHomeSpotlightsQueryKey } from '../../api/generated/home/home';
import { SPOTLIGHT_INTERVAL_MS } from './SpotlightHero';

const HOME = {
  spotlights: 'GET /api/home/spotlights',
  boxOffice: 'GET /api/home/box-office',
  nowPlaying: 'GET /api/home/now-playing',
  upcoming: 'GET /api/home/upcoming',
  topRatings: 'GET /api/home/top-ratings',
  recentRecords: 'GET /api/home/recent-records',
} as const;

function homeRoutes(overrides: Partial<Record<keyof typeof HOME, Route>> = {}): Record<string, Route> {
  const defaults: Record<keyof typeof HOME, Route> = {
    spotlights: () => jsonResponse(homeSpotlightsFixture),
    boxOffice: () => jsonResponse(homeBoxOfficeFixture),
    nowPlaying: () => jsonResponse(homeNowPlayingFixture),
    upcoming: () => jsonResponse(homeUpcomingFixture),
    topRatings: () => jsonResponse(homeTopRatingsFixture),
    recentRecords: () => jsonResponse(homeRecentRecordsFixture),
  };
  const merged = { ...defaults, ...overrides };
  return Object.fromEntries(Object.entries(HOME).map(([name, key]) => [key, merged[name as keyof typeof HOME]]));
}

function section(name: string): HTMLElement {
  return screen.getByRole('region', { name });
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

afterEach(() => {
  vi.useRealTimers();
});

describe('HomePage', () => {
  it('섹션 6개를 서버 렌더링 홈과 같은 순서로 따로 불러 그린다', async () => {
    const api = mockAuthApi({ routes: homeRoutes() });
    renderRoute('/');

    expect(await screen.findByRole('heading', { level: 3, name: '겨울의 영사기사' })).toBeTruthy();
    await screen.findByText('필름이 끊기는 소리까지 따뜻했다.');

    const titles = screen.getAllByRole('heading', { level: 2 }).map((heading) => heading.textContent);
    expect(titles).toEqual([
      '오늘의 무라벨 스포트라이트',
      '박스오피스 TOP 10',
      '현재 상영작',
      '곧 개봉해요',
      '이 주의 무라벨 명화',
      '최근 감상평',
    ]);
    for (const key of Object.values(HOME)) expect(api.keys()).toContain(key);
    expect(document.title).toBe('무라벨');
  });

  it('스포트라이트: 선정 시점 평점과 영화 상세 링크', async () => {
    mockAuthApi({ routes: homeRoutes() });
    renderRoute('/');

    const hero = await screen.findByRole('region', { name: '오늘의 무라벨 스포트라이트' });
    expect(within(hero).getByText('The Winter Projectionist')).toBeTruthy();
    expect(within(hero).getByText('7.7')).toBeTruthy();
    expect(within(hero).getByText('91%')).toBeTruthy();
    expect(within(hero).getByRole('link', { name: '겨울의 영사기사 영화 정보 보기' }).getAttribute('href')).toBe(
      '/movie/9400001',
    );
  });

  it('박스오피스·현재 상영작·곧 개봉해요: 링크와 표기', async () => {
    mockAuthApi({ routes: homeRoutes() });
    renderRoute('/');

    const boxOffice = await screen.findByRole('list', { name: '박스오피스 순위' });
    expect(within(section('박스오피스 TOP 10')).getByText(/12월 10일 관객 수 기준/)).toBeTruthy();
    const ranked = within(boxOffice).getByRole('link', { name: '1위 마지막 상영, 누적 3,456,789명' });
    expect(ranked.getAttribute('href')).toBe('/movie/9400101');
    expect(within(ranked).getByText('누적 3,456,789명')).toBeTruthy();
    // TMDB 에서 찾지 못한 영화는 링크 없이 그린다.
    expect(within(boxOffice).getAllByRole('link')).toHaveLength(1);
    expect(within(boxOffice).getAllByText('찾지 못한 영화').length).toBeGreaterThan(0);
    // 링크가 없는 항목도 스크린리더가 순위를 읽는다.
    expect(within(boxOffice).getByText('2위', { exact: false }).className).toBe('visually-hidden');

    const nowPlaying = screen.getByRole('list', { name: '현재 상영작 목록' });
    expect(within(nowPlaying).getByRole('link', { name: '소금꽃, Salt Flower, 상영중' }).getAttribute('href')).toBe('/movie/9400201');

    const upcoming = screen.getByRole('list', { name: '개봉 예정작 목록' });
    const links = within(upcoming).getAllByRole('link');
    expect(links.map((link) => link.getAttribute('href'))).toEqual(['/movie/9400301', '/movie/9400302']);
    expect(within(upcoming).getByText('D-DAY')).toBeTruthy();
    expect(within(upcoming).getByText('재개봉 · D-3')).toBeTruthy();
    expect(within(upcoming).getByText('12.14 개봉')).toBeTruthy();
  });

  it('이 주의 명화·최근 감상평: 상세·기록 링크와 작성일', async () => {
    mockAuthApi({ routes: homeRoutes() });
    renderRoute('/');

    const top = await waitFor(() => section('이 주의 무라벨 명화'));
    await within(top).findByRole('link', { name: '1위 밤의 편집실, 평균 별점 4.8, 감상평 4개' });
    const topLinks = within(top).getAllByRole('link');
    expect(topLinks.map((link) => link.getAttribute('href'))).toEqual(['/movie/9400401', '/tv/9400402']);
    // 저장된 종류가 movie·tv 가 아니면 링크 없이 그린다.
    expect(within(top).getAllByText('종류를 모르는 작품').length).toBeGreaterThan(0);

    const recent = section('최근 감상평');
    await within(recent).findByText('필름이 끊기는 소리까지 따뜻했다.');
    expect(within(recent).getByRole('link', { name: '감상평 더 보기' }).getAttribute('href')).toBe('/records');
    const cards = within(recent).getAllByRole('link').filter((link) => link.getAttribute('href')?.startsWith('/records/'));
    expect(cards.map((link) => link.getAttribute('href'))).toEqual(['/records/9400501', '/records/9400502']);
    // 서버가 준 작성일(Asia/Seoul) 그대로 월.일(브라우저 시간대로 바꾸지 않음)
    expect(within(recent).getByText('12.09').getAttribute('datetime')).toBe('2026-12-09');
    expect(within(recent).getByText('★ 4.5')).toBeTruthy();
  });

  it.each(['/records', '/records/9400501'])('최근 감상평의 %s 링크는 라우터로 이동한다', async (href) => {
    mockAuthApi({ routes: { ...homeRoutes(), 'GET /api/records': () => jsonResponse(recordPage([])), 'GET /api/records/9400501': () => jsonResponse(recordFixture) } });
    const { router } = renderRoute('/');
    const recent = await waitFor(() => section('최근 감상평'));
    await within(recent).findByText('필름이 끊기는 소리까지 따뜻했다.');
    const link = within(recent).getAllByRole('link').find((candidate) => candidate.getAttribute('href') === href);
    if (!link) throw new Error(`${href} 링크가 없습니다`);
    expect(clickAndCheckPrevented(link)).toBe(true);
    await waitFor(() => {
      expect(router.state.location.pathname).toBe(href);
    });
  });

  it('한 섹션 API 가 실패해도 다른 섹션은 그리고, 그 섹션만 다시 시도할 수 있다', async () => {
    let boxOfficeCalls = 0;
    const api = mockAuthApi({
      routes: homeRoutes({
        boxOffice: () => {
          boxOfficeCalls += 1;
          return boxOfficeCalls <= 2 ? problemResponse(500, 'INTERNAL_ERROR') : jsonResponse(homeBoxOfficeFixture);
        },
      }),
    });
    renderRoute('/');

    const boxOffice = await waitFor(() => section('박스오피스 TOP 10'));
    // 5xx 는 한 번 자동으로 다시 보낸 뒤 섹션 안에서 안내한다.
    expect(await within(boxOffice).findByText('박스오피스 정보를 불러오지 못했어요.')).toBeTruthy();
    expect(boxOfficeCalls).toBe(2);
    expect(screen.getByRole('list', { name: '현재 상영작 목록' })).toBeTruthy();
    expect(screen.getByRole('heading', { level: 3, name: '겨울의 영사기사' })).toBeTruthy();

    fireEvent.click(within(boxOffice).getByRole('button', { name: '다시 시도' }));
    expect(await screen.findByRole('list', { name: '박스오피스 순위' })).toBeTruthy();
    expect(api.keys().filter((key) => key === HOME.nowPlaying)).toHaveLength(1);
  });

  it('한국어 제목이 빈 문자열이면 원제를 제목으로 보인다', async () => {
    mockAuthApi({
      routes: homeRoutes({
        nowPlaying: () => jsonResponse([{ id: 9_400_299, title: '', originalTitle: 'Untitled Night', posterUrl: null }]),
      }),
    });
    renderRoute('/');

    const list = await screen.findByRole('list', { name: '현재 상영작 목록' });
    expect(within(list).getByRole('link', { name: 'Untitled Night, 상영중' })).toBeTruthy();
    expect(within(list).queryByText('제목 정보 없음')).toBeNull();
  });

  it('빈 섹션: 스포트라이트는 숨기고, 나머지는 섹션 안에서 안내한다', async () => {
    mockAuthApi({
      routes: homeRoutes({
        spotlights: () => jsonResponse([]),
        boxOffice: () => jsonResponse({ baseDate: '2026-12-10', items: [] }),
        nowPlaying: () => jsonResponse([]),
        upcoming: () => jsonResponse([]),
        topRatings: () => jsonResponse([]),
        recentRecords: () => jsonResponse([]),
      }),
    });
    renderRoute('/');

    expect(await screen.findByText('아직 남겨진 감상평이 없어요.')).toBeTruthy();
    await screen.findByText('이번 주에 남겨진 평점이 아직 없어요.');
    expect(screen.queryByRole('region', { name: '오늘의 무라벨 스포트라이트' })).toBeNull();
    expect(screen.getByText(/박스오피스 순위를 보여 드릴 수 없어요/)).toBeTruthy();
    expect(screen.getByText(/현재 상영작을 보여 드릴 수 없어요/)).toBeTruthy();
    expect(screen.getByText(/개봉 예정작을 보여 드릴 수 없어요/)).toBeTruthy();
  });

  it('불러오는 동안 섹션은 aria-busy 로 자리를 잡는다', async () => {
    mockAuthApi({ routes: homeRoutes({ recentRecords: () => new Promise<Response>(() => undefined) }) });
    renderRoute('/');

    await screen.findByRole('list', { name: '현재 상영작 목록' });
    expect(section('최근 감상평').getAttribute('aria-busy')).toBe('true');
    expect(section('현재 상영작').getAttribute('aria-busy')).toBeNull();
  });
});

describe('HomePage 스포트라이트 캐러셀', () => {
  it('8초마다 넘기고, 정지 버튼을 누르면 멈춘다', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    stubReducedMotion(false);
    mockAuthApi({ routes: homeRoutes() });
    renderRoute('/');

    await screen.findByRole('heading', { level: 3, name: '겨울의 영사기사' });
    act(() => {
      vi.advanceTimersByTime(SPOTLIGHT_INTERVAL_MS);
    });
    expect(screen.getByRole('heading', { level: 3, name: '등대 아래 상영회' })).toBeTruthy();
    expect(screen.getByRole('button', { name: '2번째 스포트라이트: 등대 아래 상영회' }).getAttribute('aria-current')).toBe('true');

    fireEvent.click(screen.getByRole('button', { name: '스포트라이트 자동 넘김 멈춤' }));
    act(() => {
      vi.advanceTimersByTime(SPOTLIGHT_INTERVAL_MS * 2);
    });
    expect(screen.getByRole('heading', { level: 3, name: '등대 아래 상영회' })).toBeTruthy();
    expect(screen.getByRole('button', { name: '스포트라이트 자동 넘김 다시 시작' })).toBeTruthy();
  });

  it('정지 → 다시 시작 → 8초 뒤 넘어간다(버튼에 실제 포커스가 남아도)', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    stubReducedMotion(false);
    mockAuthApi({ routes: homeRoutes() });
    renderRoute('/');

    const toggle = await screen.findByRole('button', { name: '스포트라이트 자동 넘김 멈춤' });
    // 키보드·마우스로 누르면 포커스가 먼저 버튼에 간다. 버튼 자신의 포커스로는 멈춘 상태가 뒤집히지 않아야 한다.
    act(() => {
      toggle.focus();
    });
    fireEvent.click(toggle);
    expect(document.activeElement).toBe(toggle);
    expect(toggle.getAttribute('aria-label')).toBe('스포트라이트 자동 넘김 다시 시작');
    act(() => {
      vi.advanceTimersByTime(SPOTLIGHT_INTERVAL_MS * 2);
    });
    expect(screen.getByRole('heading', { level: 3, name: '겨울의 영사기사' })).toBeTruthy();

    fireEvent.click(toggle);
    expect(toggle.getAttribute('aria-label')).toBe('스포트라이트 자동 넘김 멈춤');
    act(() => {
      vi.advanceTimersByTime(SPOTLIGHT_INTERVAL_MS);
    });
    expect(screen.getByRole('heading', { level: 3, name: '등대 아래 상영회' })).toBeTruthy();
  });

  it('점 버튼·링크에 포커스가 들어오면 사용자 정지로 멈추고, 포커스가 나가도 재시작 버튼으로만 다시 돈다', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    stubReducedMotion(false);
    mockAuthApi({ routes: homeRoutes() });
    renderRoute('/');

    const second = await screen.findByRole('button', { name: '2번째 스포트라이트: 등대 아래 상영회' });
    act(() => {
      second.focus();
    });
    fireEvent.click(second);
    expect(screen.getByRole('heading', { level: 3, name: '등대 아래 상영회' })).toBeTruthy();
    expect(screen.getByRole('button', { name: '스포트라이트 자동 넘김 다시 시작' })).toBeTruthy();

    act(() => {
      second.blur();
      vi.advanceTimersByTime(SPOTLIGHT_INTERVAL_MS * 2);
    });
    expect(screen.getByRole('heading', { level: 3, name: '등대 아래 상영회' })).toBeTruthy();

    fireEvent.click(screen.getByRole('button', { name: '스포트라이트 자동 넘김 다시 시작' }));
    act(() => {
      vi.advanceTimersByTime(SPOTLIGHT_INTERVAL_MS);
    });
    expect(screen.getByRole('heading', { level: 3, name: '겨울의 영사기사' })).toBeTruthy();
  });

  it('마우스를 올린 동안과 탭이 가려진 동안은 잠시 멈추고, 벗어나면 이어서 돈다(터치는 멈추지 않음)', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    stubReducedMotion(false);
    mockAuthApi({ routes: homeRoutes() });
    renderRoute('/');

    const hero = await screen.findByRole('region', { name: '오늘의 무라벨 스포트라이트' });
    fireEvent.pointerOver(hero, { pointerType: 'mouse' });
    act(() => {
      vi.advanceTimersByTime(SPOTLIGHT_INTERVAL_MS * 2);
    });
    expect(screen.getByRole('heading', { level: 3, name: '겨울의 영사기사' })).toBeTruthy();
    // 잠시 멈춤이라 버튼은 여전히 "멈춤"이다.
    expect(screen.getByRole('button', { name: '스포트라이트 자동 넘김 멈춤' })).toBeTruthy();
    fireEvent.pointerOut(hero, { pointerType: 'mouse' });
    act(() => {
      vi.advanceTimersByTime(SPOTLIGHT_INTERVAL_MS);
    });
    expect(screen.getByRole('heading', { level: 3, name: '등대 아래 상영회' })).toBeTruthy();

    // 터치(mouseleave 가 오지 않음)는 멈추지 않는다.
    fireEvent.pointerOver(hero, { pointerType: 'touch' });
    act(() => {
      vi.advanceTimersByTime(SPOTLIGHT_INTERVAL_MS);
    });
    expect(screen.getByRole('heading', { level: 3, name: '겨울의 영사기사' })).toBeTruthy();

    // 탭이 가려지면 멈추고, 다시 보이면 이어서 돈다.
    const hidden = vi.spyOn(document, 'hidden', 'get').mockReturnValue(true);
    act(() => {
      document.dispatchEvent(new Event('visibilitychange'));
    });
    act(() => {
      vi.advanceTimersByTime(SPOTLIGHT_INTERVAL_MS * 2);
    });
    expect(screen.getByRole('heading', { level: 3, name: '겨울의 영사기사' })).toBeTruthy();
    hidden.mockReturnValue(false);
    act(() => {
      document.dispatchEvent(new Event('visibilitychange'));
    });
    act(() => {
      vi.advanceTimersByTime(SPOTLIGHT_INTERVAL_MS);
    });
    expect(screen.getByRole('heading', { level: 3, name: '등대 아래 상영회' })).toBeTruthy();
  });

  it('다시 받은 목록의 편수가 줄어도 빈 화면 없이 첫 장을 보인다', async () => {
    mockAuthApi({ routes: homeRoutes() });
    const { queryClient } = renderRoute('/');

    fireEvent.click(await screen.findByRole('button', { name: '2번째 스포트라이트: 등대 아래 상영회' }));
    expect(screen.getByRole('heading', { level: 3, name: '등대 아래 상영회' })).toBeTruthy();

    act(() => {
      queryClient.setQueryData(getGetHomeSpotlightsQueryKey(), homeSpotlightsFixture.slice(0, 1));
    });
    expect(await screen.findByRole('heading', { level: 3, name: '겨울의 영사기사' })).toBeTruthy();
    expect(screen.queryByRole('button', { name: /번째 스포트라이트/ })).toBeNull();
  });

  it('슬라이드는 모두 그려 두고(높이 고정) 보이지 않는 슬라이드는 inert 로 포커스에서 뺀다', async () => {
    mockAuthApi({ routes: homeRoutes() });
    renderRoute('/');

    await screen.findByRole('heading', { level: 3, name: '겨울의 영사기사' });
    const slides = document.querySelectorAll('[aria-roledescription="slide"]');
    expect(slides).toHaveLength(2);
    expect(slides[0]?.hasAttribute('inert')).toBe(false);
    expect(slides[1]?.hasAttribute('inert')).toBe(true);
    expect(slides[1]?.getAttribute('aria-hidden')).toBe('true');
  });

  it('움직임 줄이기를 켜면 자동으로 넘기지 않고 정지 버튼도 두지 않는다', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    stubReducedMotion(true);
    mockAuthApi({ routes: homeRoutes() });
    renderRoute('/');

    await screen.findByRole('heading', { level: 3, name: '겨울의 영사기사' });
    act(() => {
      vi.advanceTimersByTime(SPOTLIGHT_INTERVAL_MS * 2);
    });
    expect(screen.getByRole('heading', { level: 3, name: '겨울의 영사기사' })).toBeTruthy();
    expect(screen.queryByRole('button', { name: /자동 넘김/ })).toBeNull();
    expect(screen.getByRole('button', { name: '1번째 스포트라이트: 겨울의 영사기사' })).toBeTruthy();
  });
});
