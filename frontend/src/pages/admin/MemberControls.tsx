import { useEffect, useRef, type MouseEvent } from 'react';
import type { AdminUser } from '../../api/generated/model';
import { Button } from '../../components/Button/Button';
import { useDisclosure } from '../../lib/useDisclosure';
import styles from './MemberControls.module.css';
import { memberLabel } from './memberModel';
import { failureNotice, useMemberAction, type MemberActionOptions } from './memberQueries';
import { NEXT_FOCUS } from './useFocusAfterRemoval';

interface ApproveButtonProps extends Pick<MemberActionOptions, 'member' | 'adminId' | 'onFinished' | 'onForbidden'> {
  onStart: (trigger: HTMLElement) => void;
}

/** 가입 승인. 확인 창 없이 바로 처리한다. 처리 중에도 비활성으로 바꾸지 않아 키보드 포커스를 잃지 않는다. */
export function ApproveButton({ member, adminId, onStart, onFinished, onForbidden }: ApproveButtonProps) {
  const { pending, start } = useMemberAction({
    action: 'approve',
    member,
    adminId,
    onFinished,
    onForbidden,
    onFailed: (error) => {
      onFinished(failureNotice(error));
    },
  });
  return (
    <Button
      disabled={false}
      loading={pending}
      onClick={(event) => {
        if (pending) return;
        onStart(event.currentTarget);
        start();
      }}
    >
      <span className="visually-hidden">{memberLabel(member)} </span>
      승인
    </Button>
  );
}

interface MemberMenuProps {
  member: AdminUser;
  /** 처리한 뒤 다음 회원의 이 버튼으로 포커스를 이어 간다. */
  keepsPlace: boolean;
  /** trigger: 확인 창을 닫으면 포커스를 돌려줄 관리 버튼 */
  onSuspend: (trigger: HTMLElement) => void;
}

/** 행의 "관리" 메뉴. 이용 정지를 줄마다 보이지 않고 이 안에 둔다. */
export function MemberMenu({ member, keepsPlace, onSuspend }: MemberMenuProps) {
  const { open, rootRef, triggerRef, panelId, onBlur, toggle, close } = useDisclosure<HTMLDivElement>();
  const panelRef = useRef<HTMLDivElement>(null);

  // 화면 아래쪽 행에서 열면 패널이 화면 밖에 그려질 수 있다.
  useEffect(() => {
    if (open) panelRef.current?.scrollIntoView({ block: 'nearest' });
  }, [open]);

  return (
    <div ref={rootRef} className={styles.menu} data-open={open || undefined} onBlur={onBlur}>
      <button
        ref={triggerRef}
        type="button"
        className={styles.trigger}
        aria-expanded={open}
        aria-controls={panelId}
        onClick={toggle}
        {...(keepsPlace ? NEXT_FOCUS : {})}
      >
        <span className="visually-hidden">{memberLabel(member)} </span>
        관리
        <span className={styles.caret} aria-hidden="true">
          ▾
        </span>
      </button>
      <div ref={panelRef} className={styles.panel} id={panelId} hidden={!open}>
        <button
          type="button"
          className={styles.item}
          aria-haspopup="dialog"
          onClick={() => {
            close();
            if (triggerRef.current) onSuspend(triggerRef.current);
          }}
        >
          이용 정지
        </button>
      </div>
    </div>
  );
}

export function RestoreButton({ member, onRestore }: { member: AdminUser; onRestore: (trigger: HTMLElement) => void }) {
  return (
    <Button
      aria-haspopup="dialog"
      onClick={(event: MouseEvent<HTMLButtonElement>) => {
        onRestore(event.currentTarget);
      }}
      {...NEXT_FOCUS}
    >
      <span className="visually-hidden">{memberLabel(member)} </span>
      복구
    </Button>
  );
}
