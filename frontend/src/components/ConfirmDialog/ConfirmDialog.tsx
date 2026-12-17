import { useEffect, useId, useRef, type ReactNode } from 'react';
import { Announcer } from '../Announcer/Announcer';
import { Button, ButtonRouterLink } from '../Button/Button';
import { FormMessage } from '../FormMessage/FormMessage';
import styles from './ConfirmDialog.module.css';

export interface ConfirmFailure {
  message: string;
  /** 이 창에서 다음에 할 수 있는 일. none 은 닫기뿐이다. */
  next: 'retry' | 'login' | 'none';
}

interface ConfirmDialogProps {
  title: string;
  /** 무엇을 하는지와 그 결과. 창의 설명(aria-describedby)이 된다. */
  children: ReactNode;
  confirmLabel: string;
  /** danger: 삭제·탈퇴처럼 되돌리기 어려운 동작 */
  confirmVariant: 'primary' | 'danger';
  /** 마지막 시도의 오류. 없으면 null */
  error: unknown;
  describeFailure: (error: unknown) => ConfirmFailure;
  pending: boolean;
  loginHref: string;
  /** 닫으면 포커스를 돌려줄 요소. 그사이 사라졌으면 본문으로 보낸다. */
  returnFocus: HTMLElement;
  onConfirm: () => void;
  onClose: () => void;
}

/**
 * 확인 창. 네이티브 `<dialog>` 의 showModal 이 바깥을 비활성으로 만들고 포커스를 안에 가둔다.
 * 처음 포커스는 취소에 두고, Esc 는 취소와 같다. 요청 중에는 닫지 않는다.
 */
export function ConfirmDialog({
  title,
  children,
  confirmLabel,
  confirmVariant,
  error,
  describeFailure,
  pending,
  loginHref,
  returnFocus,
  onConfirm,
  onClose,
}: ConfirmDialogProps) {
  const titleId = useId();
  const descriptionId = useId();
  const dialogRef = useRef<HTMLDialogElement>(null);
  const cancelRef = useRef<HTMLButtonElement>(null);
  // 요청을 보낸 뒤 결과가 나올 때까지 true. pending 은 다음 렌더에야 바뀌므로 그 사이의 연속 클릭과 Esc 도 이 값으로 막는다.
  const confirming = useRef(false);
  const settledError = pending ? null : error;
  const failure = settledError ? describeFailure(settledError) : null;

  useEffect(() => {
    const dialog = dialogRef.current;
    if (!dialog) return undefined;
    dialog.showModal();
    cancelRef.current?.focus();
    return () => {
      dialog.close();
      const target = returnFocus.isConnected ? returnFocus : document.getElementById('main');
      target?.focus({ preventScroll: true });
    };
  }, [returnFocus]);

  // 요청 중에는 버튼이 비활성이라 포커스를 잃는다. 실패하면 안전한 쪽(취소)으로 돌려준다.
  useEffect(() => {
    if (!settledError) return;
    confirming.current = false;
    cancelRef.current?.focus();
  }, [settledError]);

  function handleConfirm() {
    if (confirming.current) return;
    confirming.current = true;
    onConfirm();
  }

  return (
    <dialog
      ref={dialogRef}
      className={styles.dialog}
      role="alertdialog"
      aria-labelledby={titleId}
      aria-describedby={descriptionId}
      onCancel={(event) => {
        // 닫는 것은 React 상태로만 한다(언마운트할 때 close 한다).
        event.preventDefault();
        if (!confirming.current) onClose();
      }}
      onClose={(event) => {
        // 브라우저는 거듭 누른 Esc 를 cancel 로 막지 못하게 하기도 한다. 요청 중이면 다시 열고, 아니면 닫힌 것으로 본다.
        // close 이벤트는 늦게 온다. 그사이 다시 열렸으면(개발 모드의 effect 재실행) 지난 이벤트다.
        if (event.currentTarget.open) return;
        if (confirming.current) event.currentTarget.showModal();
        else onClose();
      }}
    >
      <h2 id={titleId} className={styles.title}>
        {title}
      </h2>
      <div id={descriptionId} className={styles.description}>
        {children}
      </div>
      <Announcer urgency="assertive" message={failure?.message} />
      {failure && <FormMessage tone="error">{failure.message}</FormMessage>}
      <div className={styles.actions}>
        <Button ref={cancelRef} disabled={pending} onClick={onClose}>
          {failure?.next === 'none' ? '닫기' : '취소'}
        </Button>
        {failure?.next === 'login' && (
          <ButtonRouterLink variant="primary" to={loginHref}>
            로그인하기
          </ButtonRouterLink>
        )}
        {(!failure || failure.next === 'retry') && (
          <Button variant={confirmVariant} loading={pending} onClick={handleConfirm}>
            {failure ? '다시 시도' : confirmLabel}
          </Button>
        )}
      </div>
    </dialog>
  );
}
