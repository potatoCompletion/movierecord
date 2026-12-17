import { isApiError, problemCode } from '../../api/http';
import { ConfirmDialog, type ConfirmFailure } from '../../components/ConfirmDialog/ConfirmDialog';
import styles from './DeleteRecordDialog.module.css';

export const DELETE_MESSAGES = {
  loginExpired: '로그인이 만료됐어요. 다시 로그인하면 이 감상평으로 돌아와요.',
  forbidden: '이 감상평을 삭제할 권한이 없어요. 작성자나 관리자만 삭제할 수 있어요.',
  rejected: '요청을 확인하지 못했어요. 페이지를 새로고침한 뒤 다시 시도해 주세요.',
  network: '네트워크에 연결되어 있는지 확인한 뒤 다시 시도해 주세요.',
  failed: '삭제하지 못했어요. 잠시 뒤에 다시 시도해 주세요.',
} as const;

function failureFrom(error: unknown): ConfirmFailure {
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
  /** 닫으면 포커스를 돌려줄 요소 */
  returnFocus: HTMLElement;
  onConfirm: () => void;
  onClose: () => void;
}

/** 감상평 삭제 확인 창. 창의 동작(포커스, Esc, 요청 중 닫기 방지)은 ConfirmDialog 가 맡는다. */
export function DeleteRecordDialog({ title, error, deleting, loginHref, returnFocus, onConfirm, onClose }: DeleteRecordDialogProps) {
  return (
    <ConfirmDialog
      title="감상평을 삭제할까요?"
      confirmLabel="삭제"
      confirmVariant="danger"
      error={error}
      describeFailure={failureFrom}
      pending={deleting}
      loginHref={loginHref}
      returnFocus={returnFocus}
      onConfirm={onConfirm}
      onClose={onClose}
    >
      <p className={styles.recordTitle}>{title}</p>
      <p>삭제하면 되돌릴 수 없어요.</p>
    </ConfirmDialog>
  );
}
