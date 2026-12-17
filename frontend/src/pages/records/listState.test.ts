import { describe, expect, it } from 'vitest';
import { recordSummary } from '../../test/fixtures';
import { groupByMonth, myRecordsHref, pageItems, parseListState, recordsHref } from './listState';

describe('parseListState', () => {
  it.each([
    ['', { page: 0, sort: 'latest', filter: 'all' }],
    ['page=2&sort=rating&filter=mine', { page: 2, sort: 'rating', filter: 'mine' }],
    ['sort=TITLE', { page: 0, sort: 'title', filter: 'all' }],
    ['page=-1&sort=oldest&filter=others', { page: 0, sort: 'latest', filter: 'all' }],
    ['page=1.5', { page: 0, sort: 'latest', filter: 'all' }],
    ['page=abc', { page: 0, sort: 'latest', filter: 'all' }],
    ['page=1000000', { page: 1_000_000, sort: 'latest', filter: 'all' }],
    ['page=1000001', { page: 0, sort: 'latest', filter: 'all' }],
    ['page=99999999999', { page: 0, sort: 'latest', filter: 'all' }],
  ])('?%s', (search, expected) => {
    expect(parseListState(new URLSearchParams(search))).toEqual(expected);
  });
});

describe('recordsHref', () => {
  it('기본값은 쿼리에서 뺀다', () => {
    expect(recordsHref({ page: 0, sort: 'latest', filter: 'all' })).toBe('/records');
    expect(recordsHref({ page: 3, sort: 'title', filter: 'mine' })).toBe('/records?page=3&sort=title&filter=mine');
  });

  it('마이페이지의 내 기록은 filter 없이 page·sort 만 쓴다', () => {
    expect(myRecordsHref({ page: 0, sort: 'latest' })).toBe('/my-page/records');
    expect(myRecordsHref({ page: 3, sort: 'title' })).toBe('/my-page/records?page=3&sort=title');
  });
});

describe('groupByMonth', () => {
  it('연·월이 같은 이웃끼리 묶고 순서를 지킨다(해가 다르면 다른 달이다)', () => {
    const dates = ['2026-12-09', '2026-12-01', '2026-11-30', '2025-12-31'];
    const groups = groupByMonth(dates.map((watchedDate, index) => recordSummary({ id: index + 1, watchedDate })));
    expect(groups.map((group) => [group.label, group.records.map((record) => record.id)])).toEqual([
      ['2026년 12월', [1, 2]],
      ['2026년 11월', [3]],
      ['2025년 12월', [4]],
    ]);
  });
});

describe('pageItems', () => {
  it.each([
    [0, 1, [0]],
    [0, 3, [0, 1, 2]],
    [0, 10, [0, 1, 'gap', 9]],
    [5, 10, [0, 'gap', 4, 5, 6, 'gap', 9]],
    // 하나만 건너뛰면 줄임표 대신 그 번호를 보인다.
    [3, 10, [0, 1, 2, 3, 4, 'gap', 9]],
    [9, 10, [0, 'gap', 8, 9]],
  ])('현재 %i, 전체 %i', (current, total, expected) => {
    expect(pageItems(current, total)).toEqual(expected);
  });
});
