/** 허용하는 이미지 출처. 운영 CSP 의 img-src 와 같게 유지한다. */
const IMAGE_ORIGIN = 'https://image.tmdb.org';

/**
 * API 가 준 이미지 URL(TMDB CDN 완성 URL)을 그대로 쓰되, TMDB 이미지 CDN(https) 이 아닌 값은 버린다.
 * 클라이언트에서 URL 을 조립하지 않는다(design-direction 5-4).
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
