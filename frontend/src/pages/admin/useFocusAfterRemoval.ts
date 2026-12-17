import { useEffect, useRef, type RefObject } from 'react';

/** 행이 사라졌을 때 이어서 포커스할 버튼의 표시. 눌러도 바로 처리되지 않는 버튼(관리 메뉴, 복구)에만 단다. */
export const NEXT_FOCUS = { 'data-next-focus': '' } as const;
const NEXT_FOCUS_SELECTOR = '[data-next-focus]';

interface Place {
  trigger: HTMLElement;
  section: HTMLElement | null;
  index: number;
}

function nextTarget({ section, index }: Place): HTMLElement | null {
  if (!section?.isConnected) return null;
  const buttons = section.querySelectorAll<HTMLElement>(NEXT_FOCUS_SELECTOR);
  return buttons[Math.min(index, buttons.length - 1)] ?? section.querySelector<HTMLElement>('h2');
}

/**
 * 처리한 회원의 행이 목록에서 사라질 때 포커스를 잃지 않게 한다. 처리를 시작할 때 누른 버튼을 remember 로 기억해 두면, 그 버튼이
 * 사라진 뒤 같은 자리에 온 회원의 버튼, 없으면 목록 제목, 목록도 없으면 title 로 옮긴다. 그사이 사용자가 포커스를 옮겼으면 두지 않는다.
 */
export function useFocusAfterRemoval(title: RefObject<HTMLElement | null>) {
  const place = useRef<Place | null>(null);

  useEffect(() => {
    const left = place.current;
    if (!left || left.trigger.isConnected) return;
    place.current = null;
    const active = document.activeElement;
    if (active && active !== document.body) return;
    (nextTarget(left) ?? title.current ?? document.getElementById('main'))?.focus();
  });

  return (trigger: HTMLElement) => {
    const section = trigger.closest('section');
    const buttons = Array.from(section?.querySelectorAll<HTMLElement>(NEXT_FOCUS_SELECTOR) ?? []);
    place.current = { trigger, section, index: Math.max(buttons.indexOf(trigger), 0) };
  };
}
