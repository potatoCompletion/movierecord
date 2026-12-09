import { describe, expect, it } from 'vitest';
import { safeNextPath } from './safeNextPath';

describe('safeNextPath', () => {
  it.each([
    ['/records', '/records'],
    ['/records/new?tmdbId=27205&type=movie', '/records/new?tmdbId=27205&type=movie'],
    ['/my-page#stats', '/my-page#stats'],
    ['/records/new?tmdbId=1#a', '/records/new?tmdbId=1#a'],
    ['/', '/'],
  ])('같은 오리진 경로 %s 는 받는다', (raw, expected) => {
    expect(safeNextPath(raw)).toBe(expected);
  });

  it.each([
    null,
    undefined,
    '',
    'records',
    'https://evil.example/x',
    'javascript:alert(1)',
    '//evil.example/x',
    '/\\evil.example/x',
    '/\t/evil.example',
    '/\n/evil.example',
    '/ /evil.example',
    '/records\\..\\x',
  ])('위험한 값 %j 는 거절한다', (raw) => {
    expect(safeNextPath(raw)).toBeNull();
  });

  // 원문 검사는 통과하지만 점 세그먼트를 정리하면 `//host` 가 되는 값.
  it.each([
    '/.//evil.example',
    '/..//evil.example',
    '/%2e//evil.example',
    '/%2E%2E//evil.example',
    '/records/..//evil.example/x',
    '/records/../..//evil.example',
    '/././/evil.example?x=1',
  ])('정규화 후 다른 호스트가 되는 %j 는 거절한다', (raw) => {
    expect(safeNextPath(raw)).toBeNull();
  });

  it('쿼리에서 디코딩된 값도 같은 규칙으로 거절한다', () => {
    const next = new URLSearchParams('next=%2F.%2F%2Fevil.com').get('next');
    expect(next).toBe('/.//evil.com');
    expect(safeNextPath(next)).toBeNull();
  });

  it('점 세그먼트가 있어도 같은 오리진 경로로 정리되면 정리된 경로를 돌려준다', () => {
    expect(safeNextPath('/records/../my-page')).toBe('/my-page');
  });

  it('퍼센트 인코딩은 경로 문자열일 뿐 호스트를 바꾸지 않으므로 그대로 둔다', () => {
    expect(safeNextPath('/%2F%2Fevil.example')).toBe('/%2F%2Fevil.example');
  });
});
