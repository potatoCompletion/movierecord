import type { ReactNode } from 'react';
import { ConfirmDialog } from '../../components/ConfirmDialog/ConfirmDialog';
import { formatDotDateOf } from '../../lib/format';
import styles from './ConfirmMemberDialog.module.css';
import { actionFailure } from './memberMessages';
import { memberName, signInMethod } from './memberModel';
import { useMemberAction, type MemberActionOptions } from './memberQueries';

interface DialogCopy {
  title: string;
  confirmLabel: string;
  confirmVariant: 'primary' | 'danger';
  effects: ReactNode;
}

const COPY: Readonly<Record<'suspend' | 'restore', DialogCopy>> = {
  suspend: {
    title: '이 회원의 이용을 정지할까요?',
    confirmLabel: '이용 정지',
    confirmVariant: 'danger',
    effects: (
      <>
        <p>이 회원의 로그인이 끊기고, 다시 로그인할 수 없게 돼요.</p>
        <p>계정과 남긴 기록은 지워지지 않아요. 나중에 이용 정지 회원에서 복구할 수 있어요.</p>
      </>
    ),
  },
  restore: {
    title: '이 회원을 복구할까요?',
    confirmLabel: '복구',
    confirmVariant: 'primary',
    effects: <p>다시 로그인할 수 있게 돼요. 이용 정지할 때 끊긴 로그인은 되살아나지 않아요.</p>,
  },
};

interface ConfirmMemberDialogProps extends Omit<MemberActionOptions, 'action' | 'onFailed'> {
  action: 'suspend' | 'restore';
  loginHref: string;
  returnFocus: HTMLElement;
  onClose: () => void;
}

/** 이용 정지·복구 확인 창. 끝났으면 창을 닫고, 다시 해 볼 수 있는 오류는 창 안에서 알린다. */
export function ConfirmMemberDialog({ action, member, adminId, loginHref, returnFocus, onFinished, onForbidden, onClose }: ConfirmMemberDialogProps) {
  const { title, confirmLabel, confirmVariant, effects } = COPY[action];
  const { pending, error, start } = useMemberAction({
    action,
    member,
    adminId,
    onFinished: (notice) => {
      onClose();
      onFinished(notice);
    },
    onForbidden: () => {
      onClose();
      onForbidden();
    },
  });
  const method = signInMethod(member);

  return (
    <ConfirmDialog
      title={title}
      confirmLabel={confirmLabel}
      confirmVariant={confirmVariant}
      error={error}
      describeFailure={actionFailure}
      pending={pending}
      loginHref={loginHref}
      returnFocus={returnFocus}
      onConfirm={start}
      onClose={onClose}
    >
      <p className={styles.member}>{memberName(member)}</p>
      <p className={styles.detail}>
        {method.kind === 'social' ? method.label : `아이디 ${method.username}`} · {formatDotDateOf(member.createdAt)} 가입
      </p>
      {effects}
    </ConfirmDialog>
  );
}
