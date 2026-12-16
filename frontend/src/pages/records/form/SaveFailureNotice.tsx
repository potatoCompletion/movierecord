import { Button, ButtonRouterLink } from '../../../components/Button/Button';
import { FormMessage } from '../../../components/FormMessage/FormMessage';
import { NEW_RECORD_HREF, recordHref } from '../../../lib/contentLinks';
import styles from './RecordForm.module.css';
import { SAVE_MESSAGES, type SaveFailure } from './saveFailure';

export const MY_RECORDS_HREF = '/records?filter=mine';

/** 새 탭에서 열어 쓰던 폼을 그대로 둔다. */
const NEW_TAB = { target: '_blank', rel: 'noopener' } as const;

interface SaveFailureNoticeProps {
  failure: SaveFailure;
  recordId: number | null;
  loginHref: string;
  /** 임시 저장을 쓸 수 없는 브라우저인지 */
  draftFailed: boolean;
  onAlreadySaved: () => void;
}

/** 저장 버튼 위의 폼 수준 오류와 그다음에 할 수 있는 일. 다시 저장하는 것은 아래 저장 버튼이 맡는다. */
export function SaveFailureNotice({ failure, recordId, loginHref, draftFailed, onAlreadySaved }: SaveFailureNoticeProps) {
  return (
    <div className={styles.failure}>
      <FormMessage tone="error">{failureText(failure, draftFailed)}</FormMessage>
      <div className={styles.failureActions}>
        {failure.next === 'checkFirst' && (
          <>
            <ButtonRouterLink to={MY_RECORDS_HREF} {...NEW_TAB}>
              내 감상평 확인하기(새 탭)
            </ButtonRouterLink>
            <Button onClick={onAlreadySaved}>이미 저장됐어요</Button>
          </>
        )}
        {failure.next === 'login' && <LoginLink href={loginHref} draftFailed={draftFailed} />}
        {failure.next === 'openRecord' && recordId !== null && (
          <ButtonRouterLink to={recordHref(recordId)}>감상평 보기</ButtonRouterLink>
        )}
        {failure.next === 'writeNew' && (
          <ButtonRouterLink to={NEW_RECORD_HREF} {...NEW_TAB}>
            새 감상평 쓰기(새 탭)
          </ButtonRouterLink>
        )}
      </div>
    </div>
  );
}

export function failureText(failure: SaveFailure, draftFailed: boolean): string {
  return failure.next === 'login' && draftFailed ? SAVE_MESSAGES.expiredNotKept : failure.message;
}

/** 쓰는 동안 로그인이 만료됐을 때의 안내(저장을 누르기 전). */
export function ExpiredNotice({ loginHref, draftFailed }: { loginHref: string; draftFailed: boolean }) {
  return (
    <div className={styles.failure}>
      <FormMessage tone="info">{draftFailed ? SAVE_MESSAGES.expiredNotKept : SAVE_MESSAGES.expired}</FormMessage>
      <div className={styles.failureActions}>
        <LoginLink href={loginHref} draftFailed={draftFailed} />
      </div>
    </div>
  );
}

/** 임시 저장이 안 되면 이 화면을 떠나는 순간 입력을 잃으므로 새 탭에서 로그인하게 한다. */
function LoginLink({ href, draftFailed }: { href: string; draftFailed: boolean }) {
  return (
    <ButtonRouterLink to={href} {...(draftFailed && NEW_TAB)}>
      {draftFailed ? '로그인하기(새 탭)' : '로그인하기'}
    </ButtonRouterLink>
  );
}
