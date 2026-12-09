/**
 * 로그인 후 돌아갈 경로(`next` 쿼리) 검사. open redirect 를 막기 위해 같은 오리진의 경로만 받는다.
 * 서버(backend 의 SameOriginPaths)와 같은 규칙이다.
 *
 * - `/` 로 시작해야 한다. 스킴(`https:`, `javascript:`)이나 상대 경로는 거절한다.
 * - `//host`, `/\host` 는 브라우저가 다른 호스트로 해석하므로 거절한다.
 * - 백슬래시·공백·제어 문자를 거절한다(브라우저는 URL 의 탭·줄바꿈을 지우므로 `/\t/host` 도 `//host` 가 된다).
 * - 마지막으로 실제 URL 로 해석해 오리진이 같은지 한 번 더 본다.
 */
// eslint-disable-next-line no-control-regex -- 제어 문자를 거절하는 것이 목적이다.
const UNSAFE_CHARS = /[\\\s\u0000-\u001f\u007f]/;

export function safeNextPath(raw: string | null | undefined): string | null {
  if (!raw || !raw.startsWith('/') || raw.startsWith('//')) return null;
  if (UNSAFE_CHARS.test(raw)) return null;
  try {
    const resolved = new URL(raw, window.location.origin);
    if (resolved.origin !== window.location.origin) return null;
    return resolved.pathname + resolved.search + resolved.hash;
  } catch {
    return null;
  }
}
