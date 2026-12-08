/**
 * API 가 준 이미지 URL(TMDB CDN 완성 URL)을 그대로 쓰되, https 가 아닌 값은 버린다.
 * 클라이언트에서 URL 을 조립하지 않는다(design-direction 5-4).
 */
export function safeImageUrl(value: string | null | undefined): string | null {
  if (!value) return null;
  try {
    return new URL(value).protocol === 'https:' ? value : null;
  } catch {
    return null;
  }
}
