import { act, screen, waitFor, within } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import type { MyStats } from '../../api/generated/model';
import { currentUserQueryKey } from '../../auth/session';
import { myStatsFixture, recordFixture } from '../../test/fixtures';
import { adminFixture, jsonResponse, mockAuthApi, problemResponse, userFixture, type Route } from '../../test/mockApi';
import { renderRoute } from '../../test/renderRoute';
import { invalidateRecordViews } from '../records/recordQueries';

const STATS = 'GET /api/me/stats';

function openStats(stats: Partial<MyStats> = {}, reply: Route = () => jsonResponse({ ...myStatsFixture, ...stats })) {
  const api = mockAuthApi({ user: userFixture, routes: { [STATS]: reply } });
  return { api, ...renderRoute('/my-page') };
}

const textOf = (element: HTMLElement | null | undefined) => (element?.textContent ?? '').replace(/\s+/g, ' ').trim();

describe('StatsPage 숫자', () => {
  it('올해 편수를 문장으로, 나머지를 정의 목록으로 보인다', async () => {
    openStats();
    expect(textOf(await screen.findByText(/을 기록했어요/))).toBe('올해 8편을 기록했어요');
    const facts = screen.getAllByRole('term').map((term) => [term.textContent, textOf(term.nextElementSibling as HTMLElement)]);
    expect(facts).toEqual([
      ['전체', '12편'],
      ['올해', '8편'],
      ['이번 달', '2편'],
      ['평균 별점', '4.0점'],
    ]);
    expect(document.title).toBe('내 통계 — 무라벨');
    expect(screen.getByRole('heading', { level: 1, name: '내 통계' })).toBeTruthy();
  });

  it('올해 기록이 없으면 그에 맞는 문장을 쓴다', async () => {
    openStats({ yearlyCount: 0, monthlyCount: 0 });
    expect(await screen.findByText('올해는 아직 기록한 작품이 없어요')).toBeTruthy();
    expect(screen.queryByText(/을 기록했어요/)).toBeNull();
  });
});

describe('StatsPage 월별 기록', () => {
  it('12개월을 읽을 수 있고, 0건인 달에는 막대도 건수도 그리지 않는다', async () => {
    openStats();
    const chart = await screen.findByRole('region', { name: '월별 기록' });
    const months = within(chart).getAllByRole('listitem');
    expect(months).toHaveLength(12);
    const spoken = months.map((month) => textOf(month.querySelector<HTMLElement>('.visually-hidden')));
    expect(spoken.slice(0, 2)).toEqual(['2025년 7월 1편', '2025년 8월 0편']);
    expect(spoken[6]).toBe('2026년 1월 4편');

    const bars = months.map((month) => month.querySelector<HTMLElement>('[data-bar]'));
    expect(bars.map((bar) => bar !== null)).toEqual(myStatsFixture.monthlyCounts.map((month) => month.count > 0));
    expect(bars[6]?.style.height).toBe('100%');
    expect(bars[0]?.style.height).toBe('25%');
    expect(textOf(months[6]?.querySelector<HTMLElement>('[data-count]'))).toBe('4');
    expect(months[1]?.querySelector('[data-count]')).toBeNull();
    // 해가 바뀌는 곳.
    expect(within(chart).getByText('2025년')).toBeTruthy();
    expect(within(chart).getByText('2026년')).toBeTruthy();
  });
});

describe('StatsPage 감정 분포', () => {
  it('건수가 같은 감정은 조각 너비와 비율이 같고, 이름과 건수를 함께 적는다', async () => {
    openStats();
    const section = await screen.findByRole('region', { name: '감정 분포' });
    expect(within(section).getAllByRole('listitem').map(textOf)).toEqual(['여운 5건 33%', '웃김 5건 33%', '슬픔 5건 33%']);
    const widths = [...section.querySelectorAll<HTMLElement>('[data-segment]')].map((segment) => segment.style.flexGrow);
    expect(widths).toEqual(['5', '5', '5']);
  });

  it('감정 데이터가 없으면 구역을 두지 않는다', async () => {
    openStats({ emotionDistribution: [] });
    await screen.findByRole('region', { name: '월별 기록' });
    expect(screen.queryByRole('region', { name: '감정 분포' })).toBeNull();
  });
});

describe('StatsPage 취향 적중률', () => {
  it('편수는 비율 × 전체를 반올림해 구하고 퍼센트는 보조로 적는다', async () => {
    openStats();
    const section = await screen.findByRole('region', { name: '취향 적중률' });
    expect(within(section).getByText('12편 중 9편이 내 취향이었어요')).toBeTruthy();
    expect(within(section).getByText('75%')).toBeTruthy();
  });

  it('맞은 작품이 없으면 그렇게 적는다', async () => {
    openStats({ tasteMatchRate: 0 });
    expect(await screen.findByText('12편 중 내 취향과 맞은 작품은 아직 없어요')).toBeTruthy();
  });

  it('null 이면 구역을 두지 않는다', async () => {
    openStats({ tasteMatchRate: null });
    await screen.findByRole('region', { name: '월별 기록' });
    expect(screen.queryByRole('region', { name: '취향 적중률' })).toBeNull();
  });
});

describe('StatsPage 상태', () => {
  it('불러오는 중임을 알린다', async () => {
    openStats({}, () => new Promise<Response>(() => undefined));
    await waitFor(() => {
      expect(screen.getAllByRole('status').map((region) => region.textContent)).toContain('통계를 불러오는 중이에요');
    });
  });

  it('기록이 0건이면 서버 렌더링 화면과 같은 문구와 작성 링크만 둔다', async () => {
    openStats({ totalCount: 0, yearlyCount: 0, monthlyCount: 0, averageRating: null, tasteMatchRate: null, emotionDistribution: [] });
    expect(await screen.findByRole('heading', { name: '아직 기록된 감상평이 없어요' })).toBeTruthy();
    expect(screen.getByText('방금 본 영화의 첫 한 줄을 남겨보세요.')).toBeTruthy();
    expect(screen.getByRole('link', { name: '첫 감상평 등록하기' }).getAttribute('href')).toBe('/records/new');
    expect(screen.queryByRole('region', { name: '월별 기록' })).toBeNull();
  });

  it('실패하면 탭은 그대로 두고 다시 시도하게 한다', async () => {
    let fail = true;
    openStats({}, () => (fail ? problemResponse(500, 'INTERNAL_ERROR') : jsonResponse(myStatsFixture)));
    expect(await screen.findByRole('heading', { name: '통계를 불러오지 못했어요' })).toBeTruthy();
    expect(screen.getByRole('navigation', { name: '마이페이지' })).toBeTruthy();
    fail = false;
    act(() => {
      screen.getByRole('button', { name: '다시 시도' }).click();
    });
    expect(await screen.findByRole('region', { name: '월별 기록' })).toBeTruthy();
  });

  it('다른 사용자로 바뀌면 이전 사용자의 통계를 보이지 않고 다시 부른다', async () => {
    const { api, queryClient } = openStats();
    await screen.findByText(/을 기록했어요/);
    act(() => {
      queryClient.setQueryData(currentUserQueryKey, adminFixture);
    });
    await waitFor(() => {
      expect(screen.queryByText(/을 기록했어요/)).toBeNull();
    });
    await screen.findByText(/을 기록했어요/);
    expect(api.keys().filter((key) => key === STATS)).toHaveLength(2);
  });

  it('기록이 바뀌면 통계를 다시 부른다', async () => {
    const { api, queryClient } = openStats();
    await screen.findByText(/을 기록했어요/);
    act(() => {
      invalidateRecordViews(queryClient, [recordFixture.content]);
    });
    await waitFor(() => {
      expect(api.keys().filter((key) => key === STATS)).toHaveLength(2);
    });
  });
});
