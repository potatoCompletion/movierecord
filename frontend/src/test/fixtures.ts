import type {
  BadGatewayResponse,
  BookingLink,
  InternalErrorResponse,
  MovieDetailResponse,
  NotFoundResponse,
  PersonDetail,
  SearchResultItem,
  ServiceUnavailableResponse,
  TvDetailResponse,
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

// ── 영화·TV·검색(가상의 작품) ─────────────────────────────────
export const movieFixture: MovieDetailResponse = {
  movie: {
    id: 9_300_001,
    title: '겨울의 영사기사',
    originalTitle: 'The Winter Projectionist',
    tagline: '마지막 필름이 돌아가는 밤',
    overview: '문을 닫는 단관 극장의 영사기사가 마지막 상영을 준비한다.\n\n관객은 단 한 명이다.',
    posterPath: '/fixture-movie.jpg',
    posterUrl: 'https://image.tmdb.org/t/p/w342/fixture-movie.jpg',
    backdropUrl: 'https://image.tmdb.org/t/p/w1280/fixture-backdrop.jpg',
    releaseDate: '2025-11-20',
    runtime: 118,
    genres: ['드라마', '가족'],
  },
  ratings: [
    { source: 'TMDB', value: '7.8', maxScore: '/10', voteCount: 1234 },
    { source: 'IMDb', value: '7.5/10', maxScore: null, voteCount: null },
    { source: 'Rotten Tomatoes', value: '91%', maxScore: null, voteCount: null },
  ],
  murabel: { averageRating: 4.25, recordCount: 2 },
  records: [
    { id: 9_400_001, nickname: '영사기사', watchedDate: '2025-12-01', rating: 4.5, oneLiner: '필름 냄새가 나는 영화' },
    { id: 9_400_002, nickname: '관리인', watchedDate: '2025-11-28', rating: 4, oneLiner: null },
  ],
};

export const tvFixture: TvDetailResponse = {
  tv: {
    id: 9_300_101,
    name: '등대지기들',
    originalName: '등대지기들',
    overview: '외딴 섬 등대를 지키는 세 사람의 사계절.',
    posterPath: null,
    posterUrl: null,
    backdropUrl: null,
    firstAirDate: '2024-03-02',
    numberOfSeasons: 2,
    numberOfEpisodes: 16,
    genres: ['드라마'],
  },
  ratings: [{ source: 'TMDB', value: '8.1', maxScore: '/10', voteCount: 87 }],
  murabel: { averageRating: null, recordCount: 0 },
  records: [],
};

export const bookingLinksFixture: BookingLink[] = [
  { cinema: 'CGV', url: 'https://cgv.co.kr/cnm/movieBook/movie', kind: 'MAIN' },
  { cinema: '롯데시네마', url: 'https://www.lottecinema.co.kr/NLCHS/Ticketing?link_movieCd=99999', kind: 'DIRECT' },
  { cinema: '메가박스', url: 'https://www.megabox.co.kr/booking', kind: 'MAIN' },
  { cinema: '기타 영화관', url: 'https://search.naver.com/search.naver?query=fixture', kind: 'SEARCH' },
];

export const searchResultsFixture: SearchResultItem[] = [
  { id: 9_300_001, mediaType: 'movie', title: '겨울의 영사기사', posterUrl: 'https://image.tmdb.org/t/p/w185/fixture-movie.jpg', releaseDate: '2025-11-20' },
  { id: 9_300_101, mediaType: 'tv', title: '등대지기들', posterUrl: null, releaseDate: '2024-03-02' },
  { id: 9_000_001, mediaType: 'person', title: '한서윤', posterUrl: 'https://image.tmdb.org/t/p/w185/fixture-profile.jpg', releaseDate: null },
];
