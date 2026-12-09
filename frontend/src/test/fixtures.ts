import type {
  BadGatewayResponse,
  InternalErrorResponse,
  NotFoundResponse,
  PersonDetail,
  ServiceUnavailableResponse,
} from '../api/generated/model';

// 가상의 인물·작품. 실제 인물 데이터를 쓰지 않는다. 이미지는 형식만 맞춘 TMDB CDN 경로다.
export const personFixture: PersonDetail = {
  id: 9_000_001,
  name: '한서윤',
  profileUrl: 'https://image.tmdb.org/t/p/w342/fixture-profile.jpg',
  knownForDepartment: 'Acting',
  birthday: '1986-04-17',
  biography:
    '연극 무대에서 연기를 시작해 독립영화로 스크린에 데뷔했다. 작은 역할에서도 인물의 사정을 끝까지 붙드는 연기로 알려져 있다.\n\n최근에는 시리즈물과 장편을 오가며 주연을 맡고 있다.',
  filmography: [
    { tmdbId: 9_100_001, mediaType: 'movie', title: '겨울의 영사기사', year: '2025', posterUrl: 'https://image.tmdb.org/t/p/w185/fixture-1.jpg' },
    { tmdbId: 9_100_002, mediaType: 'tv', title: '등대지기들', year: '2024', posterUrl: 'https://image.tmdb.org/t/p/w185/fixture-2.jpg' },
    { tmdbId: 9_100_003, mediaType: 'movie', title: '마지막 상영', year: '2022', posterUrl: 'https://image.tmdb.org/t/p/w185/fixture-3.jpg' },
    { tmdbId: 9_100_004, mediaType: 'movie', title: '녹슨 철길 위에서', year: '2021', posterUrl: 'https://image.tmdb.org/t/p/w185/fixture-4.jpg' },
    { tmdbId: 9_100_005, mediaType: 'tv', title: '밤의 편집실', year: '2019', posterUrl: null },
    { tmdbId: 9_100_006, mediaType: 'movie', title: '소금꽃', year: '2017', posterUrl: 'https://image.tmdb.org/t/p/w185/fixture-6.jpg' },
    { tmdbId: 9_100_007, mediaType: 'movie', title: '여름, 정류장', year: '2015', posterUrl: 'https://image.tmdb.org/t/p/w185/fixture-7.jpg' },
    { tmdbId: 9_100_008, mediaType: 'movie', title: null, year: null, posterUrl: null },
  ],
};

export const notFoundProblem: NotFoundResponse = {
  type: 'about:blank',
  title: 'Not Found',
  status: 404,
  detail: '요청한 콘텐츠를 찾을 수 없어요.',
  instance: '/api/people/9000001',
  code: 'CONTENT_NOT_FOUND',
};

export const unavailableProblem: ServiceUnavailableResponse = {
  type: 'about:blank',
  title: 'Service Unavailable',
  status: 503,
  detail: '외부 서비스가 일시적으로 응답하지 않아요.',
  instance: '/api/people/9000001',
  code: 'EXTERNAL_UNAVAILABLE',
};

export const internalProblem: InternalErrorResponse = {
  type: 'about:blank',
  title: 'Internal Server Error',
  status: 500,
  detail: '서버에서 요청을 처리하지 못했어요.',
  instance: '/api/people/9000001',
  code: 'INTERNAL_ERROR',
};

/** TMDB 가 인증·권한 오류처럼 다시 시도해도 같은 4xx 를 줄 때(서버 쪽 문제). */
export const externalErrorProblem: BadGatewayResponse = {
  type: 'about:blank',
  title: 'Bad Gateway',
  status: 502,
  detail: '외부 서비스에서 정보를 가져오지 못했습니다. 잠시 후 다시 시도해주세요.',
  instance: '/api/people/9000001',
  code: 'EXTERNAL_ERROR',
};
