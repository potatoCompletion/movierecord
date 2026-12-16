import { useEffect, useRef } from 'react';
import { isApiError, problemCode } from '../../api/http';
import { Announcer } from '../../components/Announcer/Announcer';
import { Button, ButtonRouterLink } from '../../components/Button/Button';
import { FormMessage } from '../../components/FormMessage/FormMessage';
import styles from './DeleteRecordDialog.module.css';

export const DELETE_MESSAGES = {
  loginExpired: '로그인이 만료됐어요. 다시 로그인하면 이 감상평으로 돌아와요.',
  forbidden: '이 감상평을 삭제할 권한이 없어요. 작성자나 관리자만 삭제할 수 있어요.',
  rejected: '요청을 확인하지 못했어요. 페이지를 새로고침한 뒤 다시 시도해 주세요.',
  network: '네트워크에 연결되어 있는지 확인한 뒤 다시 시도해 주세요.',
  failed: '삭제하지 못했어요. 잠시 뒤에 다시 시도해 주세요.',
} as const;

interface Failure {
  message: string;
  /** 이 창에서 다음에 할 수 있는 일. none 은 닫기뿐이다. */
  next: 'retry' | 'login' | 'none';
}

function failureFrom(error: unknown): Failure {
  if (problemCode(error) === 'RECORD_FORBIDDEN') return { message: DELETE_MESSAGES.forbidden, next: 'none' };
  switch (isApiError(error) ? error.status : undefined) {
    case 401:
      return { message: DELETE_MESSAGES.loginExpired, next: 'login' };
    case 403:
      return { message: DELETE_MESSAGES.rejected, next: 'none' };
    case 0:
      return { message: DELETE_MESSAGES.network, next: 'retry' };
    default:
      return { message: DELETE_MESSAGES.failed, next: 'retry' };
  }
}

interface DeleteRecordDialogProps {
  /** 지울 기록의 작품 제목 */
  title: string;
  /** 마지막 삭제 시도의 오류 */
  error: unknown;
  deleting: boolean;
  loginHref: string;
  /** 닫으면 포커스를 돌려줄 요소. 그사이 사라졌으면 본문으로 보낸다. */
  returnFocus: HTMLElement;
  onConfirm: () => void;
  onClose: () => void;
}

/**
 * 삭제 확인 창. 네이티브 `<dialog>` 의 showModal 이 바깥을 비활성으로 만들고 포커스를 안에 가둔다.
 * 처음 포커스는 취소에 두고, Esc 는 취소와 같다. 요청 중에는 닫지 않는다.
 */
export function DeleteRecordDialog({ title, error, deleting, loginHref, returnFocus, onConfirm, onClose }: DeleteRecordDialogProps) {
  const dialogRef = useRef<HTMLDialogElement>(null);
  const cancelRef = useRef<HTMLButtonElement>(null);
  // 삭제 요청을 보낸 뒤 결과가 나올 때까지 true. deleting 은 다음 렌더에야 바뀌므로 그 사이의 연속 클릭과 Esc 도 이 값으로 막는다.
  const confirming = useRef(false);
  const settledError = deleting ? null : error;
  const failure = settledError ? failureFrom(settledError) : null;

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
      aria-labelledby="delete-dialog-title"
      aria-describedby="delete-dialog-description"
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
      <h2 id="delete-dialog-title" className={styles.title}>
        감상평을 삭제할까요?
      </h2>
      <div id="delete-dialog-description" className={styles.description}>
        <p className={styles.recordTitle}>{title}</p>
        <p>삭제하면 되돌릴 수 없어요.</p>
      </div>
      <Announcer urgency="assertive" message={failure?.message} />
      {failure && <FormMessage tone="error">{failure.message}</FormMessage>}
      <div className={styles.actions}>
        <Button ref={cancelRef} disabled={deleting} onClick={onClose}>
          {failure?.next === 'none' ? '닫기' : '취소'}
        </Button>
        {failure?.next === 'login' && (
          <ButtonRouterLink variant="primary" to={loginHref}>
            로그인하기
          </ButtonRouterLink>
        )}
        {(!failure || failure.next === 'retry') && (
          <Button variant="danger" loading={deleting} onClick={handleConfirm}>
            {failure ? '다시 시도' : '삭제'}
          </Button>
        )}
      </div>
    </dialog>
  );
}
