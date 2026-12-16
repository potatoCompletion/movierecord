import type { ContentMediaType, SearchMediaType } from '../api/generated/model';

/** 영화·TV·인물 상세 경로. API 가 준 숫자 ID 와 enum 으로만 만든다(문자열을 경로에 그대로 넣지 않는다). */
export function detailHref(mediaType: SearchMediaType, tmdbId: number): string {
  switch (mediaType) {
    case 'movie':
      return `/movie/${String(tmdbId)}`;
    case 'tv':
      return `/tv/${String(tmdbId)}`;
    case 'person':
      return `/person/${String(tmdbId)}`;
  }
}

/** 감상평 상세 경로(SPA). */
export function recordHref(recordId: number): string {
  return `/records/${String(recordId)}`;
}

/** 감상평 수정 화면. 아직 서버 렌더링이라 일반 링크(전체 페이지 이동)로만 쓴다. */
export function recordEditHref(recordId: number): string {
  return `${recordHref(recordId)}/edit`;
}

/** 작품을 고르지 않은 감상평 작성 화면. 아직 서버 렌더링이다. */
export const NEW_RECORD_HREF = '/records/new';

interface RecordFormLinkInput {
  tmdbId: number;
  mediaType: ContentMediaType;
  title: string;
  posterPath: string | null | undefined;
}

/**
 * 서버 렌더링 기록 작성 화면으로 가는 링크. 영화·TV 상세 템플릿의
 * `@{/records/new(tmdbId=..., mediaType=..., title=..., posterPath=...)}`와 같은 파라미터다.
 * 포스터가 없으면 posterPath 를 빼고 보낸다(서버는 없는 것과 같게 본다).
 */
export function recordFormHref({ tmdbId, mediaType, title, posterPath }: RecordFormLinkInput): string {
  const params = new URLSearchParams({ tmdbId: String(tmdbId), mediaType, title });
  if (posterPath) params.set('posterPath', posterPath);
  return `${NEW_RECORD_HREF}?${params.toString()}`;
}

/** 로그인 화면으로 가되, 로그인 뒤 지금 화면(경로 + 쿼리)으로 돌아오게 한다. 서버 렌더링 화면의 loginUrl 과 같다. */
export function loginHrefReturningTo(pathWithSearch: string): string {
  return `/auth/login?next=${encodeURIComponent(pathWithSearch)}`;
}

/** 검색 화면 경로. 검색어는 쿼리 문자열로 인코딩한다. */
export function searchHref(query: string): string {
  return `/search?${new URLSearchParams({ q: query }).toString()}`;
}
