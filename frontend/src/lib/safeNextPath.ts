/**
 * 로그인 후 돌아갈 경로(`next` 쿼리) 검사. open redirect 를 막기 위해 같은 오리진의 경로만 받는다.
 * 서버(backend 의 SameOriginPaths)와 같은 규칙이다.
 *
 * 1. 원문: `/` 로 시작해야 하고 `//`·`/\` 로 시작하면 안 된다. 백슬래시·공백·제어 문자를 거절한다
 *    (브라우저는 URL 의 탭·줄바꿈을 지우므로 `/\t/host` 도 `//host` 가 된다). 스킴·상대 경로도 여기서 걸러진다.
 * 2. 정규화 결과: URL 로 해석하면 점 세그먼트(`.`, `..`, 퍼센트 인코딩된 점 포함)가 정리되어 경로가 달라질 수 있다.
 *    정리된 경로를 다시 1과 같이 검사하고, 그 경로를 한 번 더 해석해도 같은 오리진인지 본다.
 *    정리된 결과로 이동하므로 브라우저가 실제로 가는 경로와 검사한 경로가 같다.
 */
// eslint-disable-next-line no-control-regex -- 제어 문자를 거절하는 것이 목적이다.
const UNSAFE_CHARS = /[\\\s\u0000-\u001f\u007f]/;

function looksLikeSameOriginPath(path: string): boolean {
  return path.startsWith('/') && !path.startsWith('//') && !UNSAFE_CHARS.test(path);
}

function resolveSameOrigin(path: string): URL | null {
  try {
    const resolved = new URL(path, window.location.origin);
    return resolved.origin === window.location.origin ? resolved : null;
  } catch {
    return null;
  }
}

export function safeNextPath(raw: string | null | undefined): string | null {
  if (!raw || !looksLikeSameOriginPath(raw)) return null;
  const resolved = resolveSameOrigin(raw);
  if (!resolved) return null;
  const normalized = resolved.pathname + resolved.search + resolved.hash;
  // 점 세그먼트가 정리된 뒤 `//host` 처럼 바뀌면, 그 문자열로 이동할 때 브라우저는 다른 호스트로 해석한다.
  if (!looksLikeSameOriginPath(normalized)) return null;
  const again = resolveSameOrigin(normalized);
  if (!again || again.pathname + again.search + again.hash !== normalized) return null;
  return normalized;
}
