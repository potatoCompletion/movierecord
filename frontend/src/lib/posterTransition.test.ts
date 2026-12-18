import { describe, expect, it } from 'vitest';
import { posterTransitionName, posterTransitionState, readPosterTransition, sameImageFile } from './posterTransition';

const W500 = 'https://image.tmdb.org/t/p/w500/abc.jpg';
const W342 = 'https://image.tmdb.org/t/p/w342/abc.jpg';

describe('posterTransitionName', () => {
  it('같은 작품이라도 목록이 다르면 이름이 다르다', () => {
    const boxOffice = posterTransitionName('box-office', 'a', 1);
    const nowPlaying = posterTransitionName('now-playing', 'a', 1);
    expect(boxOffice).not.toBe(nowPlaying);
  });

  it('같은 목록이라도 홈을 다시 그리면(scope 가 다르면) 이름이 다르다', () => {
    expect(posterTransitionName('upcoming', 'a', 7)).not.toBe(posterTransitionName('upcoming', 'b', 7));
  });

  it('읽기 쪽 검사를 통과하는 이름을 만든다', () => {
    const name = posterTransitionName('now-playing', 'k3', 42);
    expect(readPosterTransition(posterTransitionState(name, W500))).toEqual({ name, posterUrl: W500 });
  });
});

describe('readPosterTransition', () => {
  const name = posterTransitionName('box-office', 'a', 1);

  it.each([
    ['state 없음', null],
    ['다른 모양', { other: true }],
    ['문자열', 'poster'],
    ['이름 없음', { posterTransition: { posterUrl: W500 } }],
    ['포스터 없음', { posterTransition: { name } }],
    ['TMDB 가 아닌 포스터', { posterTransition: { name, posterUrl: 'https://evil.example/a.jpg' } }],
    ['javascript: 주소', { posterTransition: { name, posterUrl: 'javascript:alert(1)' } }],
    ['계정이 붙은 주소', { posterTransition: { name, posterUrl: 'https://u:p@image.tmdb.org/t/p/w500/a.jpg' } }],
    ['형식이 다른 이름', { posterTransition: { name: 'header', posterUrl: W500 } }],
    ['CSS 를 깨는 이름', { posterTransition: { name: 'poster-box-office-a-1; color:red', posterUrl: W500 } }],
  ])('안전하지 않거나 모양이 다르면 버린다: %s', (_label, state) => {
    expect(readPosterTransition(state)).toBeNull();
  });
});

describe('sameImageFile', () => {
  it('크기만 다른 같은 TMDB 파일이면 true', () => {
    expect(sameImageFile(W500, W342)).toBe(true);
  });

  it('파일이 다르거나 값이 없으면 false', () => {
    expect(sameImageFile(W500, 'https://image.tmdb.org/t/p/w342/other.jpg')).toBe(false);
    expect(sameImageFile(W500, null)).toBe(false);
    expect(sameImageFile(null, W342)).toBe(false);
    expect(sameImageFile('not a url', 'not a url')).toBe(false);
  });
});
