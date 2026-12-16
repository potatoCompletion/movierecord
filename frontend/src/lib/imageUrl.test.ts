import { describe, expect, it } from 'vitest';
import { posterUrlFromPath, safeImageUrl } from './imageUrl';

describe('posterUrlFromPath', () => {
  it('TMDB 이미지 주소와 고정된 크기로만 만든다', () => {
    expect(posterUrlFromPath('/aB_c-1.jpg')).toBe('https://image.tmdb.org/t/p/w342/aB_c-1.jpg');
    expect(posterUrlFromPath('abc.webp')).toBe('https://image.tmdb.org/t/p/w342/abc.webp');
    expect(safeImageUrl(posterUrlFromPath('/a.jpg'))).not.toBeNull();
  });

  it.each([
    null,
    '',
    '/',
    '//evil.example/a.jpg',
    'https://evil.example/a.jpg',
    '/../a.jpg',
    '/%2e%2e/a.jpg',
    '/a.jpg?x=1',
    '/a.jpg\n',
    '/a.gif',
    `/${'a'.repeat(255)}.jpg`,
  ])('형식에 맞지 않으면 null: %j', (path) => {
    expect(posterUrlFromPath(path)).toBeNull();
  });
});
