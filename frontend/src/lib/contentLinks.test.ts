import { describe, expect, it } from 'vitest';
import { detailHref, loginHrefReturningTo, recordFormHref, searchHref } from './contentLinks';

describe('contentLinks', () => {
  it('detailHref: 종류별 상세 경로', () => {
    expect(detailHref('movie', 27205)).toBe('/movie/27205');
    expect(detailHref('tv', 1399)).toBe('/tv/1399');
    expect(detailHref('person', 287)).toBe('/person/287');
  });

  it('recordFormHref: 서버 렌더링 기록 작성 화면과 같은 파라미터, 제목은 인코딩', () => {
    expect(recordFormHref({ tmdbId: 1, mediaType: 'movie', title: '톰 & 제리?', posterPath: '/a.jpg' })).toBe(
      '/records/new?tmdbId=1&mediaType=movie&title=%ED%86%B0+%26+%EC%A0%9C%EB%A6%AC%3F&posterPath=%2Fa.jpg',
    );
    expect(recordFormHref({ tmdbId: 2, mediaType: 'tv', title: 'x', posterPath: null })).toBe(
      '/records/new?tmdbId=2&mediaType=tv&title=x',
    );
  });

  it('loginHrefReturningTo, searchHref: 값을 쿼리로 인코딩', () => {
    expect(loginHrefReturningTo('/movie/1?x=1')).toBe('/auth/login?next=%2Fmovie%2F1%3Fx%3D1');
    expect(searchHref('a&b=c')).toBe('/search?q=a%26b%3Dc');
  });
});
