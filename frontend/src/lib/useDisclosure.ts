import { useEffect, useId, useRef, useState, type FocusEvent } from 'react';

/**
 * 버튼을 누르면 펼쳐지는 작은 패널(예매하기, 회원 관리). 메뉴(role=menu)가 아니라 펼침(disclosure)이다.
 * Esc 는 닫고 버튼으로 포커스를 돌린다. 바깥 클릭과 포커스 이탈도 닫는다. 패널 안의 항목을 고르면 호출부가 close 를 부른다.
 */
export function useDisclosure<Root extends HTMLElement>() {
  const [open, setOpen] = useState(false);
  const rootRef = useRef<Root>(null);
  const triggerRef = useRef<HTMLButtonElement>(null);
  const panelId = useId();

  useEffect(() => {
    if (!open) return;
    function onPointerDown(event: PointerEvent) {
      if (event.target instanceof Node && rootRef.current?.contains(event.target)) return;
      setOpen(false);
    }
    function onKeyDown(event: KeyboardEvent) {
      if (event.key !== 'Escape') return;
      setOpen(false);
      triggerRef.current?.focus();
    }
    document.addEventListener('pointerdown', onPointerDown);
    document.addEventListener('keydown', onKeyDown);
    return () => {
      document.removeEventListener('pointerdown', onPointerDown);
      document.removeEventListener('keydown', onKeyDown);
    };
  }, [open]);

  /**
   * 포커스가 밖의 요소로 옮겨 가면(Tab 등) 닫는다. relatedTarget 이 null 이면 무시한다: Safari 는 링크·버튼을 눌러도
   * 포커스를 주지 않아 null 이 오므로, 여기서 닫으면 항목을 누르기 전에 패널이 사라진다. 그때 닫기는 바깥 pointerdown·Esc 가 맡는다.
   */
  function onBlur(event: FocusEvent<Root>) {
    const next = event.relatedTarget;
    if (next === null) return;
    if (next instanceof Node && event.currentTarget.contains(next)) return;
    setOpen(false);
  }

  return {
    open,
    rootRef,
    triggerRef,
    panelId,
    onBlur,
    toggle: () => {
      setOpen((value) => !value);
    },
    close: () => {
      setOpen(false);
    },
  };
}
