import { describe, expect, it } from 'vitest';
import { safeNextPath } from './safeNextPath';

describe('safeNextPath', () => {
  it.each([
    ['/records', '/records'],
    ['/records/new?tmdbId=27205&type=movie', '/records/new?tmdbId=27205&type=movie'],
    ['/my-page#stats', '/my-page#stats'],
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

  it('퍼센트 인코딩은 경로 문자열일 뿐 호스트를 바꾸지 않으므로 그대로 둔다', () => {
    expect(safeNextPath('/%2F%2Fevil.example')).toBe('/%2F%2Fevil.example');
  });
});
