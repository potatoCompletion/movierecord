/** 허용하는 이미지 출처. 운영 CSP 의 img-src 와 같게 유지한다. */
const IMAGE_ORIGIN = 'https://image.tmdb.org';

/**
 * API 가 준 이미지 URL(TMDB CDN 완성 URL)을 그대로 쓰되, TMDB 이미지 CDN(https) 이 아닌 값은 버린다.
 * API 가 URL 을 주는 곳에서는 클라이언트가 조립하지 않는다(design-direction 5-4). 예외는 {@link posterUrlFromPath} 하나다.
 */
export function safeImageUrl(value: string | null | undefined): string | null {
  if (!value) return null;
  try {
    const url = new URL(value);
    const hasCredentials = url.username !== '' || url.password !== '';
    return url.origin === IMAGE_ORIGIN && !hasCredentials ? value : null;
  } catch {
    return null;
  }
}

/** 서버(backend 의 TmdbImagePath)가 받는 이미지 경로 형식과 길이. */
const IMAGE_PATH = /^\/?[A-Za-z0-9_-]+\.(?:jpg|jpeg|png|webp|svg)$/;
const IMAGE_PATH_MAX = 255;

/** 서버가 받는 형식의 TMDB 포스터 경로면 그대로, 아니면 null(포스터 없음). 쿼리와 임시 저장에서 읽은 값에 쓴다. */
export function safePosterPath(value: string | null | undefined): string | null {
  return value && value.length <= IMAGE_PATH_MAX && IMAGE_PATH.test(value) ? value : null;
}

/**
 * 포스터 경로만 있을 때(작성 화면의 쿼리, 임시 저장)의 포스터 URL. 기록 응답의 thumbnailUrl 과 같은 크기(w342)다.
 * 출처와 크기는 고정이고 형식 검사를 통과한 파일 이름만 붙인다.
 */
export function posterUrlFromPath(path: string | null | undefined): string | null {
  const safe = safePosterPath(path);
  return safe === null ? null : `${IMAGE_ORIGIN}/t/p/w342/${safe.replace(/^\//, '')}`;
}
