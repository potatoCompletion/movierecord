import { useEffect, useRef } from 'react';

/**
 * 오류를 그린 다음 렌더에서 포커스를 옮긴다(오류 메시지나 첫 오류 필드로).
 * 상태를 바꾸는 쪽에서 focusAfterRender(() => ref.current) 를 부르면, 그 상태가 그려진 뒤 대상에 포커스한다.
 */
export function useFocusAfterRender(): (target: () => HTMLElement | null) => void {
  const pending = useRef<(() => HTMLElement | null) | null>(null);
  useEffect(() => {
    const target = pending.current;
    if (!target) return;
    pending.current = null;
    target()?.focus();
  });
  return (target) => {
    pending.current = target;
  };
}
