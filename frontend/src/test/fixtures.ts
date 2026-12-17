import type {
  AdminUser,
  BadGatewayResponse,
  BookingLink,
  ExternalRating,
  HomeBoxOffice,
  HomeNowPlayingMovie,
  HomeRecentRecord,
  HomeSpotlight,
  HomeTopRating,
  HomeUpcomingMovie,
  InternalErrorResponse,
  MovieDetailResponse,
  MyStats,
  NotFoundResponse,
  PersonDetail,
  RecordPage,
  RecordResponse,
  RecordSummary,
  SearchResultItem,
  ServiceUnavailableResponse,
  TitleSearchItem,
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
  ratings: [{ source: 'TMDB', value: '7.8', maxScore: '/10', voteCount: 1234 }],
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

/** 상세 본문과 따로 받는 OMDb 평점(GET /api/movies/{id}/ratings). */
export const movieRatingsFixture: ExternalRating[] = [
  { source: 'IMDb', value: '7.5/10', maxScore: null, voteCount: null },
  { source: 'Rotten Tomatoes', value: '91%', maxScore: null, voteCount: null },
];

export const tvRatingsFixture: ExternalRating[] = [{ source: 'IMDb', value: '8.4/10', maxScore: null, voteCount: null }];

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

// ── 홈(GET /api/home/*). 가상의 작품·닉네임이다. ──────────────────────────
export const homeSpotlightsFixture: HomeSpotlight[] = [
  {
    tmdbId: 9_400_001,
    mediaType: 'movie',
    title: '겨울의 영사기사',
    originalTitle: 'The Winter Projectionist',
    posterUrl: 'https://image.tmdb.org/t/p/w500/fixture-spot-1.jpg',
    backdropUrl: 'https://image.tmdb.org/t/p/w1280/fixture-spot-1b.jpg',
    releaseYear: '2025',
    overview: '폐관을 앞둔 단관 극장의 마지막 겨울.',
    tmdbRating: 7.66,
    rtScore: '91%',
  },
  {
    tmdbId: 9_400_002,
    mediaType: 'movie',
    title: '등대 아래 상영회',
    originalTitle: null,
    posterUrl: null,
    backdropUrl: null,
    releaseYear: null,
    overview: null,
    tmdbRating: null,
    rtScore: null,
  },
];

export const homeBoxOfficeFixture: HomeBoxOffice = {
  baseDate: '2026-12-10',
  items: [
    {
      rank: 1,
      title: '마지막 상영',
      audienceAccumulated: 3_456_789,
      posterUrl: 'https://image.tmdb.org/t/p/w342/fixture-bo-1.jpg',
      tmdbId: 9_400_101,
      mediaType: 'movie',
    },
    { rank: 2, title: '찾지 못한 영화', audienceAccumulated: 12_000, posterUrl: null, tmdbId: null, mediaType: null },
  ],
};

export const homeNowPlayingFixture: HomeNowPlayingMovie[] = [
  {
    id: 9_400_201,
    title: '소금꽃',
    originalTitle: 'Salt Flower',
    posterUrl: 'https://image.tmdb.org/t/p/w500/fixture-np-1.jpg',
  },
];

export const homeUpcomingFixture: HomeUpcomingMovie[] = [
  { id: 9_400_301, title: '여름, 정류장', originalTitle: 'Summer Stop', posterUrl: null, releaseDate: '2026-12-11', ddays: 0, reRelease: false },
  {
    id: 9_400_302,
    title: '녹슨 철길 위에서',
    originalTitle: 'On the Rusty Rail',
    posterUrl: 'https://image.tmdb.org/t/p/w500/fixture-up-2.jpg',
    releaseDate: '2026-12-14',
    ddays: 3,
    reRelease: true,
  },
];

export const homeTopRatingsFixture: HomeTopRating[] = [
  { rank: 1, tmdbId: 9_400_401, mediaType: 'movie', title: '밤의 편집실', posterUrl: null, averageRating: 4.75, reviewCount: 4 },
  { rank: 2, tmdbId: 9_400_402, mediaType: 'tv', title: '등대지기들', posterUrl: null, averageRating: 4.5, reviewCount: 2 },
  { rank: 3, tmdbId: 9_400_403, mediaType: null, title: '종류를 모르는 작품', posterUrl: null, averageRating: 4, reviewCount: 1 },
];

export const homeRecentRecordsFixture: HomeRecentRecord[] = [
  {
    id: 9_400_501,
    title: '겨울의 영사기사',
    posterUrl: 'https://image.tmdb.org/t/p/w342/fixture-rr-1.jpg',
    nickname: '영사기사',
    createdDate: '2026-12-09',
    rating: 4.5,
    oneLiner: '필름이 끊기는 소리까지 따뜻했다.',
    goodPoints: '마지막 상영 장면',
  },
  {
    id: 9_400_502,
    title: '소금꽃',
    posterUrl: null,
    nickname: '관객',
    createdDate: '2026-12-08',
    rating: null,
    oneLiner: null,
    goodPoints: null,
  },
];

// ── 감상 기록(GET /api/records). 가상의 작품·닉네임이다. ─────────────────────
export function recordSummary(overrides: Partial<RecordSummary> & { id: number }): RecordSummary {
  return {
    title: '겨울의 영사기사',
    watchedDate: '2026-12-09',
    thumbnailUrl: 'https://image.tmdb.org/t/p/w342/fixture-record.jpg',
    rating: 4.5,
    emotions: ['LINGERING'],
    oneLiner: '필름이 끊기는 소리까지 따뜻했다.',
    nickname: '영사기사',
    editable: false,
    ...overrides,
  };
}

export function recordPage(content: RecordSummary[], overrides: Partial<RecordPage> = {}): RecordPage {
  return { content, page: 0, size: 20, totalElements: content.length, totalPages: 1, first: true, last: true, ...overrides };
}

export const recordFixture: RecordResponse = {
  id: 9_500_001,
  title: '겨울의 영사기사',
  watchedDate: '2026-12-09',
  thumbnailUrl: 'https://image.tmdb.org/t/p/w342/fixture-record.jpg',
  rating: 4.5,
  oneLiner: '필름이 끊기는 소리까지 따뜻했다.',
  goodPoints: '마지막 상영 장면.\n객석의 불이 켜지는 순간.',
  badPoints: '중반이 조금 길다.',
  immersion: 'GOOD',
  story: 'CONVINCING',
  emotions: ['SAD', 'LINGERING'],
  taste: 'MATCH',
  nickname: '영사기사',
  editable: false,
  content: { tmdbId: 9_300_001, mediaType: 'movie', posterPath: '/fixture-movie.jpg' },
};

export const titleResultsFixture: TitleSearchItem[] = [
  { id: 9_300_001, mediaType: 'movie', title: '겨울의 영사기사', posterPath: '/fixture-movie.jpg', posterUrl: 'https://image.tmdb.org/t/p/w185/fixture-movie.jpg', releaseDate: '2025-11-20' },
  { id: 9_300_101, mediaType: 'tv', title: '등대지기들', posterPath: null, posterUrl: null, releaseDate: '2024-03-02' },
];

// ── 마이페이지 통계(GET /api/me/stats). 해가 바뀌는 12개월이고 기록이 없는 달이 섞여 있다. ──────────
export const myStatsFixture: MyStats = {
  totalCount: 12,
  yearlyCount: 8,
  monthlyCount: 2,
  averageRating: 4,
  tasteMatchRate: 0.75,
  monthlyCounts: [
    { yearMonth: '2025-07', count: 1 },
    { yearMonth: '2025-08', count: 0 },
    { yearMonth: '2025-09', count: 0 },
    { yearMonth: '2025-10', count: 2 },
    { yearMonth: '2025-11', count: 1 },
    { yearMonth: '2025-12', count: 0 },
    { yearMonth: '2026-01', count: 4 },
    { yearMonth: '2026-02', count: 0 },
    { yearMonth: '2026-03', count: 1 },
    { yearMonth: '2026-04', count: 0 },
    { yearMonth: '2026-05', count: 1 },
    { yearMonth: '2026-06', count: 2 },
  ],
  // percent 는 서버가 나머지를 마지막 항목에 몰아준 값이라 건수가 같아도 다르다.
  emotionDistribution: [
    { emotion: 'LINGERING', count: 5, percent: 33 },
    { emotion: 'FUNNY', count: 5, percent: 33 },
    { emotion: 'SAD', count: 5, percent: 34 },
  ],
};

// ── 관리자 회원 목록(GET /api/admin/users). 한눈에 가짜인 값만 쓴다. ──────────
export function adminUser(overrides: Partial<AdminUser> & Pick<AdminUser, 'id'>): AdminUser {
  const number = String(overrides.id);
  return {
    username: `fake_user_${number}`,
    nickname: `가짜닉네임${number}`,
    name: `가짜이름${number}`,
    status: 'ACTIVE',
    role: 'USER',
    provider: null,
    createdAt: '2026-11-02T09:05:00+09:00',
    lastLoginAt: '2026-12-16T23:59:30+09:00',
    self: false,
    ...overrides,
  };
}

/** 소셜 회원의 username 은 제공자 이름과 소셜 계정 번호로 만든 값이라 화면에 나오면 안 된다. */
export const SOCIAL_USERNAMES = { google: 'google_000000000000001', naver: 'naver_FAKE-SOCIAL-ID' } as const;
