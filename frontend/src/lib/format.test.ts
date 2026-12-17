import { describe, expect, it } from 'vitest';
import {
  ddayLabel,
  departmentLabel,
  formatBirthday,
  formatCount,
  formatDotDate,
  formatDotDateOf,
  formatDotDateTime,
  formatDotMonthDay,
  formatMonthDay,
  formatRating,
  parseTmdbId,
  yearOf,
} from './format';
import { safeImageUrl } from './imageUrl';

describe('parseTmdbId', () => {
  it('양의 정수만 받는다', () => {
    expect(parseTmdbId('287')).toBe(287);
    expect(parseTmdbId('0')).toBeNull();
    expect(parseTmdbId('-1')).toBeNull();
    expect(parseTmdbId('12abc')).toBeNull();
    expect(parseTmdbId('..%2Fadmin')).toBeNull();
    expect(parseTmdbId(undefined)).toBeNull();
    expect(parseTmdbId('99999999999999999')).toBeNull();
    expect(parseTmdbId('2147483647')).toBe(2147483647);
    expect(parseTmdbId('2147483648')).toBeNull();
    expect(parseTmdbId('99999999999')).toBeNull();
  });

  it('서버 렌더링 경로([0-9]{1,10})처럼 앞자리 0 을 받는다', () => {
    expect(parseTmdbId('027205')).toBe(27205);
    expect(parseTmdbId('0000000001')).toBe(1);
    expect(parseTmdbId('00')).toBeNull();
    expect(parseTmdbId('02147483648')).toBeNull();
  });
});

describe('formatBirthday', () => {
  it('yyyy-MM-dd 를 한국어 날짜로 바꾸고 다른 형식은 그대로 둔다', () => {
    expect(formatBirthday('1974-01-09')).toBe('1974년 1월 9일');
    expect(formatBirthday('1974')).toBe('1974');
  });
});

describe('departmentLabel', () => {
  it('알려진 분야는 한국어로, 모르는 값은 그대로', () => {
    expect(departmentLabel('Acting')).toBe('배우');
    expect(departmentLabel('Creator')).toBe('Creator');
  });
});

describe('safeImageUrl', () => {
  it('TMDB 이미지 CDN 의 https URL 만 통과시킨다', () => {
    expect(safeImageUrl('https://image.tmdb.org/t/p/w185/a.jpg')).toBe('https://image.tmdb.org/t/p/w185/a.jpg');
    expect(safeImageUrl('https://example.com/t/p/w185/a.jpg')).toBeNull();
    expect(safeImageUrl('https://image.tmdb.org.evil.example/a.jpg')).toBeNull();
    expect(safeImageUrl('https://image.tmdb.org:8443/a.jpg')).toBeNull();
    expect(safeImageUrl('https://user@image.tmdb.org/a.jpg')).toBeNull();
    expect(safeImageUrl('javascript:alert(1)')).toBeNull();
    expect(safeImageUrl('http://image.tmdb.org/a.jpg')).toBeNull();
    expect(safeImageUrl('not a url')).toBeNull();
    expect(safeImageUrl(null)).toBeNull();
  });
});

describe('작품 상세 표기', () => {
  it('formatDotDate: yyyy-MM-dd 만 점으로 바꾼다', () => {
    expect(formatDotDate('2024-06-01')).toBe('2024.06.01');
    expect(formatDotDate('2024')).toBe('2024');
  });

  it('yearOf: 앞의 네 자리 연도', () => {
    expect(yearOf('2010-07-15')).toBe('2010');
    expect(yearOf('')).toBeNull();
    expect(yearOf(null)).toBeNull();
    expect(yearOf('미정')).toBeNull();
  });

  it('formatRating·formatCount', () => {
    expect(formatRating(4.25)).toBe('4.3');
    expect(formatRating(4)).toBe('4.0');
    expect(formatCount(37000)).toBe('37,000');
  });
});

describe('홈 화면 날짜·D-day 표기', () => {
  it('formatMonthDay: 기준일을 "M월 d일" 로', () => {
    expect(formatMonthDay('2026-12-10')).toBe('12월 10일');
    expect(formatMonthDay('2026-01-05')).toBe('1월 5일');
    expect(formatMonthDay('어제')).toBe('어제');
  });

  it('formatDotMonthDay: 날짜를 "MM.dd" 로, 날짜가 아니면 null', () => {
    expect(formatDotMonthDay('2026-12-14')).toBe('12.14');
    expect(formatDotMonthDay('2026-12-09T23:30:00+09:00')).toBeNull();
    expect(formatDotMonthDay('12/09')).toBeNull();
  });

  it('ddayLabel: 당일은 D-DAY, 재개봉은 앞에 표시', () => {
    expect(ddayLabel(0, false)).toBe('D-DAY');
    expect(ddayLabel(3, false)).toBe('D-3');
    expect(ddayLabel(3, true)).toBe('재개봉 · D-3');
  });
});

describe('서버 일시', () => {
  it('서버가 준 서울 시각을 그대로 쓰고 형식이 다르면 그대로 돌려준다', () => {
    expect(formatDotDateTime('2026-12-09T00:05:59+09:00')).toBe('2026.12.09 00:05');
    expect(formatDotDateTime('2026-12-09T21:30:00.123456+09:00')).toBe('2026.12.09 21:30');
    expect(formatDotDateOf('2026-12-09T00:05:59+09:00')).toBe('2026.12.09');
    expect(formatDotDateTime('어제')).toBe('어제');
    expect(formatDotDateOf('어제')).toBe('어제');
  });
});
