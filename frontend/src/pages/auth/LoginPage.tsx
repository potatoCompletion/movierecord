import { useMutation } from '@tanstack/react-query';
import { useEffect, useRef, useState, type SubmitEvent } from 'react';
import { Link, useSearchParams } from 'react-router';
import { login } from '../../api/generated/auth/auth';
import type { LoginRequest } from '../../api/generated/model';
import { problemCode } from '../../api/http';
import { AuthCard } from '../../components/AuthCard/AuthCard';
import { Button } from '../../components/Button/Button';
import { FormField } from '../../components/FormField/FormField';
import { FormMessage } from '../../components/FormMessage/FormMessage';
import { browserNavigation } from '../../lib/navigation';
import { safeNextPath } from '../../lib/safeNextPath';
import { useFocusAfterRender } from '../../lib/useFocusAfterRender';
import { fieldErrorsFrom } from './fieldErrors';
import { SocialLoginLinks } from './SocialLoginLinks';
import styles from './AuthPages.module.css';

/** 로그인 뒤 갈 곳. 서버 렌더링 화면이라 전체 페이지 이동이다(새 쿠키로 다시 그린다). */
export const DEFAULT_AFTER_LOGIN = '/records';

/** 서버 렌더링 로그인 화면(templates/auth/login.html)과 같은 문구. */
export const LOGIN_MESSAGES = {
  invalidCredentials: '아이디 또는 비밀번호가 올바르지 않습니다.',
  pending: '승인 대기 상태입니다. 관리자가 가입을 승인할 때까지 기다려주세요.',
  withdrawn: '탈퇴 처리된 계정입니다. 이용이 불가합니다.',
  loggedOut: '로그아웃되었습니다.',
  signupSuccess: '회원가입 신청이 완료되었습니다. 관리자 승인 후 로그인하실 수 있습니다.',
  rateLimited: '로그인 시도가 너무 많습니다. 잠시 후 다시 시도해주세요.',
  failed: '로그인하지 못했습니다. 잠시 후 다시 시도해주세요.',
  usernameRequired: '아이디를 입력해주세요.',
  passwordRequired: '비밀번호를 입력해주세요.',
} as const;

type Notice = { tone: 'error' | 'info' | 'success'; text: string };
type LoginField = keyof LoginRequest;
type LoginFieldErrors = Partial<Record<LoginField, string[]>>;

/**
 * 다른 화면이 보낸 안내 쿼리. OAuth2 실패 리다이렉트(app.auth.oauth2-redirect.*)도 같은 쿼리를 쓴다.
 * 쿼리 값은 화면에 그대로 보여 주지 않고 정해진 문구만 고른다.
 */
function noticeFromQuery(params: URLSearchParams): Notice | null {
  if (params.has('disabled')) return { tone: 'error', text: LOGIN_MESSAGES.pending };
  if (params.has('withdrawn')) return { tone: 'error', text: LOGIN_MESSAGES.withdrawn };
  if (params.has('error')) return { tone: 'error', text: LOGIN_MESSAGES.invalidCredentials };
  if (params.get('signup') === 'success') return { tone: 'success', text: LOGIN_MESSAGES.signupSuccess };
  if (params.has('logout')) return { tone: 'info', text: LOGIN_MESSAGES.loggedOut };
  return null;
}

function messageForError(error: unknown): string {
  switch (problemCode(error)) {
    case 'INVALID_CREDENTIALS':
      return LOGIN_MESSAGES.invalidCredentials;
    case 'ACCOUNT_PENDING':
      return LOGIN_MESSAGES.pending;
    case 'ACCOUNT_WITHDRAWN':
      return LOGIN_MESSAGES.withdrawn;
    case 'RATE_LIMITED':
      return LOGIN_MESSAGES.rateLimited;
    default:
      return LOGIN_MESSAGES.failed;
  }
}

function validateLogin(values: LoginRequest): LoginFieldErrors {
  const errors: LoginFieldErrors = {};
  if (values.username.trim() === '') errors.username = [LOGIN_MESSAGES.usernameRequired];
  if (values.password.trim() === '') errors.password = [LOGIN_MESSAGES.passwordRequired];
  return errors;
}

export function LoginPage() {
  const [params] = useSearchParams();
  const next = safeNextPath(params.get('next'));
  const queryNotice = noticeFromQuery(params);

  const usernameRef = useRef<HTMLInputElement>(null);
  const passwordRef = useRef<HTMLInputElement>(null);
  const messageRef = useRef<HTMLParagraphElement>(null);
  const focusAfterRender = useFocusAfterRender();

  const [fieldErrors, setFieldErrors] = useState<LoginFieldErrors>({});
  const [submitError, setSubmitError] = useState<string | null>(null);

  const mutation = useMutation({
    mutationFn: (body: LoginRequest) => login(body),
    onSuccess: () => {
      browserNavigation.assign(next ?? DEFAULT_AFTER_LOGIN);
    },
    onError: (error) => {
      const serverFieldErrors = fieldErrorsFrom<LoginField>(error, ['username', 'password']);
      if (serverFieldErrors) {
        setFieldErrors(serverFieldErrors);
        focusAfterRender(() => (serverFieldErrors.username ? usernameRef.current : passwordRef.current));
        return;
      }
      setSubmitError(messageForError(error));
      focusAfterRender(() => messageRef.current);
    },
  });

  // 안내 쿼리가 오류(승인 대기, 탈퇴, 소셜 로그인 실패)면 그 안내를 먼저 읽게 하고, 아니면 아이디 입력란에서 시작한다.
  const startsWithError = queryNotice?.tone === 'error';
  useEffect(() => {
    if (startsWithError) messageRef.current?.focus();
    else usernameRef.current?.focus();
  }, [startsWithError]);

  function handleSubmit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault();
    if (mutation.isPending) return;
    const values: LoginRequest = {
      username: usernameRef.current?.value ?? '',
      password: passwordRef.current?.value ?? '',
    };
    const errors = validateLogin(values);
    setFieldErrors(errors);
    setSubmitError(null);
    if (errors.username || errors.password) {
      focusAfterRender(() => (errors.username ? usernameRef.current : passwordRef.current));
      return;
    }
    mutation.mutate(values);
  }

  function clearFieldError(field: LoginField) {
    setFieldErrors((current) => (current[field] ? { ...current, [field]: undefined } : current));
  }

  return (
    <AuthCard
      title="다시 돌아오셨군요"
      subtitle="당신의 영화 기록이 기다리고 있어요"
      footer={
        <p>
          처음 방문하셨나요? <Link to="/auth/signup">회원가입</Link>
        </p>
      }
    >
      <title>로그인 — 무라벨</title>
      {/* 제출 오류는 role="alert" 로 넣고 포커스도 옮긴다. 쿼리 안내는 처음 그릴 때부터 있는 내용이다. */}
      {submitError ? (
        <div role="alert">
          <FormMessage tone="error" messageRef={messageRef}>
            {submitError}
          </FormMessage>
        </div>
      ) : (
        queryNotice && (
          <FormMessage tone={queryNotice.tone} messageRef={messageRef}>
            {queryNotice.text}
          </FormMessage>
        )
      )}
      <form className={styles.form} noValidate onSubmit={handleSubmit}>
        <FormField
          label="아이디"
          name="username"
          type="text"
          autoComplete="username"
          autoCapitalize="none"
          spellCheck={false}
          placeholder="아이디를 입력하세요"
          inputRef={usernameRef}
          errors={fieldErrors.username}
          onChange={() => {
            clearFieldError('username');
          }}
        />
        <FormField
          label="비밀번호"
          name="password"
          type="password"
          autoComplete="current-password"
          placeholder="비밀번호를 입력하세요"
          inputRef={passwordRef}
          errors={fieldErrors.password}
          onChange={() => {
            clearFieldError('password');
          }}
        />
        <Button type="submit" variant="primary" loading={mutation.isPending || mutation.isSuccess}>
          로그인
        </Button>
      </form>
      <SocialLoginLinks />
    </AuthCard>
  );
}
