import { useSyncExternalStore } from 'react';

const QUERY = '(prefers-reduced-motion: reduce)';

function mediaQuery(): MediaQueryList | null {
  return typeof window.matchMedia === 'function' ? window.matchMedia(QUERY) : null;
}

function subscribe(onChange: () => void): () => void {
  const list = mediaQuery();
  if (!list) return () => undefined;
  list.addEventListener('change', onChange);
  return () => {
    list.removeEventListener('change', onChange);
  };
}

/**
 * 사용자가 움직임 줄이기를 켰는지. 자동 전환·부드러운 스크롤처럼 JS 로 움직이는 것은 이 값 하나로 판단한다
 * (design-direction 2-8). matchMedia 가 없는 환경(테스트 등)은 켜지지 않은 것으로 본다.
 */
export function usePrefersReducedMotion(): boolean {
  return useSyncExternalStore(subscribe, () => mediaQuery()?.matches ?? false, () => false);
}
