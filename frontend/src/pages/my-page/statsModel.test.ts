import { describe, expect, it } from 'vitest';
import { myStatsFixture } from '../../test/fixtures';
import { emotionShares, matchedCount, monthlyColumns } from './statsModel';

describe('monthlyColumns', () => {
  it('막대 높이는 가장 많은 달을 1 로 한 비율이고, 해마다 이어진 달 수를 센다', () => {
    const { months, years } = monthlyColumns(myStatsFixture.monthlyCounts);
    expect(months).toHaveLength(12);
    expect(months[0]).toEqual({ key: '2025-07', year: 2025, month: 7, count: 1, ratio: 0.25 });
    expect(months[1]?.ratio).toBe(0);
    expect(months[6]?.ratio).toBe(1);
    expect(years).toEqual([
      { year: 2025, months: 6 },
      { year: 2026, months: 6 },
    ]);
  });

  it('모든 달이 0건이어도 나누기 오류가 없다', () => {
    const { months } = monthlyColumns([{ yearMonth: '2026-01', count: 0 }]);
    expect(months[0]?.ratio).toBe(0);
  });
});

describe('emotionShares', () => {
  it('비율은 API 의 percent 가 아니라 count 로 계산해, 건수가 같으면 같다', () => {
    const shares = emotionShares(myStatsFixture.emotionDistribution);
    expect(shares.map(({ label, count, percent }) => [label, count, percent])).toEqual([
      ['여운', 5, '33%'],
      ['웃김', 5, '33%'],
      ['슬픔', 5, '33%'],
    ]);
    expect(new Set(shares.map((share) => share.share)).size).toBe(1);
  });

  it('아주 적은 감정을 0% 로 적지 않고, 0건인 감정은 뺀다', () => {
    const shares = emotionShares([
      { emotion: 'SAD', count: 999, percent: 99 },
      { emotion: 'NONE', count: 1, percent: 1 },
      { emotion: 'SCARY', count: 0, percent: 0 },
    ]);
    expect(shares.map((share) => share.percent)).toEqual(['100%', '1% 미만']);
  });
});

describe('matchedCount', () => {
  it.each([
    [0.75, 12, 9],
    [1 / 3, 3, 1],
    [0.1 + 0.2, 10, 3],
    [29 / 49, 49, 29],
    [0, 5, 0],
    [1, 5, 5],
  ])('비율 %f, 전체 %i → %i편', (rate, total, expected) => {
    expect(matchedCount(rate, total)).toBe(expected);
  });
});
