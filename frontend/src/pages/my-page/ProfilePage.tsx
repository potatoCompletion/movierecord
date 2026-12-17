import { useEffect, useRef, useState, type SubmitEvent } from 'react';
import { useNavigate, useSearchParams } from 'react-router';
import type { CurrentUser } from '../../api/generated/model';
import { isApiError } from '../../api/http';
import { RequireUser } from '../../auth/RequireUser';
import { Announcer } from '../../components/Announcer/Announcer';
import { Button, ButtonRouterLink } from '../../components/Button/Button';
import { FormField } from '../../components/FormField/FormField';
import { FormMessage } from '../../components/FormMessage/FormMessage';
import { Skeleton } from '../../components/Skeleton/Skeleton';
import { loginHrefReturningTo } from '../../lib/contentLinks';
import { fieldErrorsFrom } from '../../lib/fieldErrors';
import { useFocusAfterRender } from '../../lib/useFocusAfterRender';
import pageStyles from './MyPage.module.css';
import { isNicknameTaken, PROFILE_MESSAGES, profileFailureMessage } from './profileMessages';
import styles from './ProfilePage.module.css';
import { useChangeNickname } from './useChangeNickname';
import { useNicknameCheck } from './useNicknameCheck';

const PROFILE_PATH = '/my-page/profile';

/** 마이페이지의 내 정보 수정(`/my-page/profile`). 폼을 연 뒤 로그인이 만료돼도 화면을 옮기지 않는다(입력을 잃지 않게). */
export function ProfilePage() {
  return (
    <RequireUser keepWhenExpired pending={<ProfileSkeleton />}>
      {(user, expired) => <Profile key={user.id} user={user} expired={expired} />}
    </RequireUser>
  );
}

function Profile({ user, expired }: { user: CurrentUser; expired: boolean }) {
  return (
    <div className={styles.profile}>
      <title>내 정보 수정 — 무라벨</title>
      <h1 className={pageStyles.title}>내 정보 수정</h1>
      <dl className={styles.current}>
        <dt>현재 닉네임</dt>
        <dd>{user.nickname}</dd>
      </dl>
      <NicknameForm userId={user.id} expired={expired} />
    </div>
  );
}

/**
 * 배포 전에 연 서버 렌더링 폼은 저장한 뒤 ?success 로 리다이렉트한다. 그 안내를 이어받고, 새로고침해도 다시 나오지 않게 쿼리를 지운다.
 */
function useSavedByServerForm(): boolean {
  const [params] = useSearchParams();
  const navigate = useNavigate();
  const success = params.has('success');
  const [received] = useState(success);
  useEffect(() => {
    if (success) void navigate(PROFILE_PATH, { replace: true, preventScrollReset: true });
  }, [success, navigate]);
  return received;
}

function NicknameForm({ userId, expired }: { userId: number; expired: boolean }) {
  const [nickname, setNickname] = useState('');
  const [saved, setSaved] = useState(useSavedByServerForm());
  const [fieldErrors, setFieldErrors] = useState<string[]>([]);
  const [saveError, setSaveError] = useState<unknown>(null);
  const { check, start: startCheck, reset: resetCheck } = useNicknameCheck(userId);
  const inputRef = useRef<HTMLInputElement>(null);
  const submitting = useRef(false);
  const focusAfterRender = useFocusAfterRender();

  function showFieldErrors(errors: string[]) {
    setFieldErrors(errors);
    focusAfterRender(() => inputRef.current);
  }

  const mutation = useChangeNickname({
    userId,
    onSaved: () => {
      submitting.current = false;
      setNickname('');
      setSaved(true);
    },
    onFailed: (error) => {
      submitting.current = false;
      if (isNicknameTaken(error)) {
        showFieldErrors([PROFILE_MESSAGES.taken]);
        return;
      }
      const serverErrors = fieldErrorsFrom(error, ['nickname'])?.nickname;
      if (serverErrors) showFieldErrors(serverErrors);
      else setSaveError(error);
    },
  });

  function clearResults() {
    resetCheck();
    setFieldErrors([]);
    setSaveError(null);
    setSaved(false);
  }

  /** 앞뒤 공백을 뺀 값. 비었으면 필드 오류를 보이고 null. 나머지 규칙은 서버가 판단한다. */
  function readNickname(): string | null {
    clearResults();
    const value = nickname.trim();
    if (value !== '') return value;
    showFieldErrors([PROFILE_MESSAGES.required]);
    return null;
  }

  function handleCheck() {
    if (submitting.current) return;
    const value = readNickname();
    if (value !== null) void startCheck(value);
  }

  function handleSubmit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault();
    // 같은 렌더 안의 연속 제출은 isPending 이 아직 false 라 ref 로 막는다.
    if (submitting.current) return;
    const value = readNickname();
    if (value === null) return;
    submitting.current = true;
    mutation.mutate(value);
  }

  const result = check.status === 'done' ? check.result : null;
  const unavailable = result && !result.available ? [result.message] : [];
  const failure = failureFrom({ expired, saveError, checkError: check.status === 'failed' ? check.error : null });

  return (
    <form className={styles.form} noValidate onSubmit={handleSubmit}>
      {/* 확인 결과와 저장 완료는 포커스를 옮기지 않으므로 라이브 영역이 읽는다. 저장의 필드 오류는 포커스를 옮겨 읽힌다. */}
      <Announcer message={saved ? PROFILE_MESSAGES.saved : result?.message} />
      <Announcer urgency="assertive" message={failure?.message} />
      {saved && <FormMessage tone="success">{PROFILE_MESSAGES.saved}</FormMessage>}
      <FormField
        label="새 닉네임"
        name="nickname"
        type="text"
        autoComplete="off"
        spellCheck={false}
        hint="2~50자. 한글, 영문, 숫자, 밑줄(_)을 쓸 수 있어요."
        value={nickname}
        readOnly={mutation.isPending}
        inputRef={inputRef}
        errors={fieldErrors.length > 0 ? fieldErrors : unavailable}
        success={result?.available ? result.message : undefined}
        onChange={(event) => {
          setNickname(event.target.value);
          clearResults();
        }}
        action={
          // 진행 중에도 비활성으로 바꾸지 않아 키보드 포커스를 잃지 않는다. 다시 누르면 새로 확인한다.
          <Button disabled={false} loading={check.status === 'checking'} onClick={handleCheck}>
            중복 확인
          </Button>
        }
      />
      {failure && (
        <div className={styles.failure}>
          <FormMessage tone="error">{failure.message}</FormMessage>
          {failure.login && (
            <ButtonRouterLink to={loginHrefReturningTo(PROFILE_PATH)} target="_blank" rel="noopener">
              로그인하기(새 탭)
            </ButtonRouterLink>
          )}
        </div>
      )}
      <div>
        {/* 위와 같은 이유로 비활성으로 바꾸지 않는다. 연속 제출은 handleSubmit 이 막는다. */}
        <Button type="submit" variant="primary" disabled={false} loading={mutation.isPending}>
          저장
        </Button>
      </div>
    </form>
  );
}

interface FailureInput {
  expired: boolean;
  saveError: unknown;
  checkError: unknown;
}

/** 폼 수준으로 보일 오류. 로그인이 만료됐으면 무엇이 실패했든 로그인부터 하게 한다. */
function failureFrom({ expired, saveError, checkError }: FailureInput): { message: string; login: boolean } | null {
  const error = saveError ?? checkError;
  if (expired || (isApiError(error) && error.status === 401)) return { message: PROFILE_MESSAGES.expired, login: true };
  if (error === null) return null;
  const fallback = saveError === null ? PROFILE_MESSAGES.checkFailed : PROFILE_MESSAGES.saveFailed;
  return { message: profileFailureMessage(error, fallback), login: false };
}

function ProfileSkeleton() {
  return (
    <div className={styles.profile} aria-busy="true">
      <title>불러오는 중 — 무라벨</title>
      <p role="status" className="visually-hidden">
        내 정보를 불러오는 중이에요
      </p>
      <Skeleton shape="text" style={{ width: '9rem', height: '2rem' }} />
      <Skeleton shape="text" style={{ width: '12rem', marginTop: 'var(--space-6)' }} />
      <Skeleton style={{ height: '44px', marginTop: 'var(--space-8)' }} />
    </div>
  );
}
