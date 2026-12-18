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
import { useCurrentUser } from '../../auth/session';
import { Announcer } from '../../components/Announcer/Announcer';
import { useFocusAfterRender } from '../../lib/useFocusAfterRender';
import { fieldErrorsFrom } from '../../lib/fieldErrors';
import { SocialLoginLinks } from './SocialLoginLinks';
import styles from './AuthPages.module.css';

/**
 * 로그인 뒤 갈 곳(감상평 목록, SPA). next 는 대상과 관계없이 전체 페이지로 이동한다.
 * 비로그인으로 받아 둔 SPA 캐시도 이때 함께 비워진다.
 */
export const DEFAULT_AFTER_LOGIN = '/records';

/** 로그인 화면 안내 문구. 일부는 서버 렌더링 시절 로그인 화면의 문구를 그대로 이어받았다. */
export const LOGIN_MESSAGES = {
  invalidCredentials: '아이디 또는 비밀번호가 올바르지 않습니다.',
  oauthFailed: '소셜 로그인을 마치지 못했습니다. 다시 시도해주세요.',
  pending: '승인 대기 상태입니다. 관리자가 가입을 승인할 때까지 기다려주세요.',
  suspended: '이용이 정지된 계정입니다. 문의가 필요하면 관리자에게 연락해주세요.',
  signupSuccess: '회원가입 신청이 완료되었습니다. 관리자 승인 후 로그인하실 수 있습니다.',
  rateLimited: '로그인 시도가 너무 많습니다. 잠시 후 다시 시도해주세요.',
  failed: '로그인하지 못했습니다. 잠시 후 다시 시도해주세요.',
  usernameRequired: '아이디를 입력해주세요.',
  passwordRequired: '비밀번호를 입력해주세요.',
  alreadyLoggedIn: '이미 로그인되어 있어요. 이동하고 있어요.',
} as const;

type Notice = { tone: 'error' | 'info' | 'success'; text: string };
type LoginField = keyof LoginRequest;
type LoginFieldErrors = Partial<Record<LoginField, string[]>>;

/**
 * 다른 화면이 보낸 안내 쿼리. OAuth2 실패 리다이렉트(app.auth.oauth2-redirect.*)가 ?disabled, ?suspended, ?oauthError 를 쓴다.
 * ?withdrawn 은 관리자 처리를 "탈퇴"라 부르던 때의 값(이용 정지와 같은 상태)이라 같은 문구를 쓴다.
 * ?error 는 서버 렌더링 로그인 화면 시절의 값(예전 북마크 등)이라 그때 문구를 그대로 쓴다.
 * 쿼리 값은 화면에 그대로 보여 주지 않고 정해진 문구만 고른다.
 */
function noticeFromQuery(params: URLSearchParams): Notice | null {
  if (params.has('disabled')) return { tone: 'error', text: LOGIN_MESSAGES.pending };
  if (params.has('suspended') || params.has('withdrawn')) return { tone: 'error', text: LOGIN_MESSAGES.suspended };
  if (params.has('oauthError')) return { tone: 'error', text: LOGIN_MESSAGES.oauthFailed };
  if (params.has('error')) return { tone: 'error', text: LOGIN_MESSAGES.invalidCredentials };
  if (params.get('signup') === 'success') return { tone: 'success', text: LOGIN_MESSAGES.signupSuccess };
  return null;
}

/**
 * next 로 받지 않는 경로. 로그인 화면 자신(/auth/*, 예전 /login)은 같은 화면이 되풀이되고, 서버의 오류 화면(/error, /error/*)은
 * 원래 화면이 아니라 오류 화면만 다시 보인다. 서버(backend 의 LoginRedirects)가 붙이는 next 와 같은 규칙이다.
 */
const EXCLUDED_NEXT_PATHS = ['/login', '/auth', '/error'];

function isExcludedNext(next: string): boolean {
  const path = next.replace(/[?#].*$/, '');
  return EXCLUDED_NEXT_PATHS.some((excluded) => path === excluded || path.startsWith(`${excluded}/`));
}

export function afterLoginTarget(rawNext: string | null): string {
  const next = safeNextPath(rawNext);
  if (!next || isExcludedNext(next)) return DEFAULT_AFTER_LOGIN;
  return next;
}

function messageForError(error: unknown): string {
  switch (problemCode(error)) {
    case 'INVALID_CREDENTIALS':
      return LOGIN_MESSAGES.invalidCredentials;
    case 'ACCOUNT_PENDING':
      return LOGIN_MESSAGES.pending;
    case 'ACCOUNT_SUSPENDED':
      return LOGIN_MESSAGES.suspended;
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
  const target = afterLoginTarget(params.get('next'));
  const queryNotice = noticeFromQuery(params);
  // 액세스 토큰이 만료된 채 로그인 화면으로 왔지만 리프레시 토큰은 살아 있는 경우, 헤더와 같은 /api/me 확인
  // (silent refresh 포함)이 사용자를 돌려준다. 그때는 폼을 보이지 않고 가려던 곳으로 보낸다.
  const { data: currentUser } = useCurrentUser();
  const alreadyLoggedIn = Boolean(currentUser);

  const usernameRef = useRef<HTMLInputElement>(null);
  const passwordRef = useRef<HTMLInputElement>(null);
  const submitting = useRef(false);
  const focusAfterRender = useFocusAfterRender();

  const [fieldErrors, setFieldErrors] = useState<LoginFieldErrors>({});
  const [submitError, setSubmitError] = useState<string | null>(null);

  const mutation = useMutation({
    mutationFn: (body: LoginRequest) => login(body),
    onSuccess: () => {
      browserNavigation.assign(target);
    },
    onError: (error) => {
      submitting.current = false;
      const serverFieldErrors = fieldErrorsFrom<LoginField>(error, ['username', 'password']);
      if (serverFieldErrors) {
        setFieldErrors(serverFieldErrors);
        focusAfterRender(() => (serverFieldErrors.username ? usernameRef.current : passwordRef.current));
        return;
      }
      // 폼 수준 오류는 Announcer 가 읽는다. 포커스는 옮기지 않는다(제출 버튼에 남는다).
      setSubmitError(messageForError(error));
    },
  });

  useEffect(() => {
    if (alreadyLoggedIn) browserNavigation.assign(target);
  }, [alreadyLoggedIn, target]);

  useEffect(() => {
    usernameRef.current?.focus();
  }, []);

  function handleSubmit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault();
    // 같은 렌더 안의 연속 제출(더블 클릭, Enter 연타)은 isPending 이 아직 false 라 ref 로 막는다.
    if (submitting.current) return;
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
    submitting.current = true;
    mutation.mutate(values);
  }

  function clearFieldError(field: LoginField) {
    setFieldErrors((current) => (current[field] ? { ...current, [field]: undefined } : current));
  }

  if (alreadyLoggedIn) {
    return (
      <AuthCard title="이미 로그인되어 있어요" subtitle="보던 화면으로 돌아가고 있어요">
        <title>로그인 — 무라벨</title>
        <Announcer message={LOGIN_MESSAGES.alreadyLoggedIn} />
        <FormMessage tone="info">{LOGIN_MESSAGES.alreadyLoggedIn}</FormMessage>
      </AuthCard>
    );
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
      {/* 스크린리더 알림은 항상 있는 라이브 영역이 맡고, 보이는 안내는 역할 없이 그린다. */}
      <Announcer urgency="assertive" message={submitError} />
      <Announcer message={submitError ? null : queryNotice?.text} />
      {submitError ? (
        <FormMessage tone="error">{submitError}</FormMessage>
      ) : (
        queryNotice && <FormMessage tone={queryNotice.tone}>{queryNotice.text}</FormMessage>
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
