import { describe, expect, it } from 'vitest';
import { departmentLabel, formatBirthday, parseTmdbId } from './format';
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
