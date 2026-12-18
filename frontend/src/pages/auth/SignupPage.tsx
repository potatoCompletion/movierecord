import { useMutation } from '@tanstack/react-query';
import { useEffect, useRef, useState, type ChangeEvent, type SubmitEvent } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router';
import { signup } from '../../api/generated/auth/auth';
import type { SignupRequest } from '../../api/generated/model';
import { problemCode } from '../../api/http';
import { AuthCard } from '../../components/AuthCard/AuthCard';
import { Button } from '../../components/Button/Button';
import { FormField } from '../../components/FormField/FormField';
import { Announcer } from '../../components/Announcer/Announcer';
import { FormMessage } from '../../components/FormMessage/FormMessage';
import { useFocusAfterRender } from '../../lib/useFocusAfterRender';
import { fieldErrorsFrom } from '../../lib/fieldErrors';
import { SIGNUP_LIMITS, SIGNUP_MESSAGES, validateSignup, type SignupErrors, type SignupField } from './signupRules';
import { AgeConfirmField } from './AgeConfirmField';
import { SocialSignupConfirm } from './SocialSignupConfirm';
import styles from './AuthPages.module.css';

const FIELDS: readonly SignupField[] = ['username', 'password', 'passwordConfirm', 'ageConfirmed'];

type TextField = Exclude<SignupField, 'ageConfirmed'>;

export const SIGNUP_FORM_MESSAGES = {
  rateLimited: '가입 요청이 너무 많습니다. 잠시 후 다시 시도해주세요.',
  failed: '가입하지 못했습니다. 잠시 후 다시 시도해주세요.',
} as const;

const EMPTY: SignupRequest = { username: '', password: '', passwordConfirm: '', ageConfirmed: false };

/**
 * 회원가입. ?social 이면 소셜 첫 가입의 만 14세 확인(SocialSignupConfirm)이다. 소셜 로그인 콜백이 처음 온 사용자를 이 주소로 보낸다
 * (backend 의 app.auth.oauth2-redirect.social-signup).
 */
export function SignupPage() {
  const [params] = useSearchParams();
  return params.has('social') ? <SocialSignupConfirm /> : <PasswordSignup />;
}

/**
 * 아이디·비밀번호 가입. 실명은 받지 않고 닉네임은 서버가 자동으로 정한다(가입 후 마이페이지에서 바꾼다).
 * 클라이언트는 즉시 피드백용 최소 검사만 하고(signupRules), 최종 판단은 서버의 400 errors[] 다.
 * 가입하면 관리자 승인 전까지 로그인할 수 없으므로 로그인 화면으로 보내 안내한다.
 */
function PasswordSignup() {
  const navigate = useNavigate();
  const [values, setValues] = useState<SignupRequest>(EMPTY);
  const [errors, setErrors] = useState<SignupErrors>({});
  const [submitError, setSubmitError] = useState<string | null>(null);

  const refs = {
    username: useRef<HTMLInputElement>(null),
    password: useRef<HTMLInputElement>(null),
    passwordConfirm: useRef<HTMLInputElement>(null),
  };
  const ageRef = useRef<HTMLInputElement>(null);
  const submitting = useRef(false);
  const focusAfterRender = useFocusAfterRender();

  useEffect(() => {
    refs.username.current?.focus();
    // 처음 한 번만. refs 는 매 렌더 새 객체지만 담긴 ref 는 같다.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  function showFieldErrors(next: SignupErrors) {
    setErrors(next);
    const first = FIELDS.find((field) => next[field]?.length);
    if (first) focusAfterRender(() => (first === 'ageConfirmed' ? ageRef.current : refs[first].current));
  }

  const mutation = useMutation({
    mutationFn: (body: SignupRequest) => signup(body),
    onSuccess: () => {
      void navigate('/auth/login?signup=success');
    },
    onError: (error) => {
      submitting.current = false;
      if (problemCode(error) === 'USERNAME_TAKEN') {
        showFieldErrors({ username: [SIGNUP_MESSAGES.usernameTaken] });
        return;
      }
      const serverErrors = fieldErrorsFrom<SignupField>(error, FIELDS);
      if (serverErrors) {
        showFieldErrors(serverErrors);
        return;
      }
      // 폼 수준 오류는 Announcer 가 읽는다. 포커스는 옮기지 않는다.
      setSubmitError(
        problemCode(error) === 'RATE_LIMITED' ? SIGNUP_FORM_MESSAGES.rateLimited : SIGNUP_FORM_MESSAGES.failed,
      );
    },
  });

  function update<F extends SignupField>(field: F, value: SignupRequest[F]) {
    setValues((current) => ({ ...current, [field]: value }));
    // 고치기 시작하면 그 필드의 오류를 지운다. 다시 제출할 때 다시 검사한다.
    setErrors((current) => (current[field] ? { ...current, [field]: undefined } : current));
  }

  function handleChange(event: ChangeEvent<HTMLInputElement>) {
    update(event.target.name as TextField, event.target.value);
  }

  function handleSubmit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault();
    // 같은 렌더 안의 연속 제출(더블 클릭, Enter 연타)은 isPending 이 아직 false 라 ref 로 막는다.
    if (submitting.current) return;
    setSubmitError(null);
    const clientErrors = validateSignup(values);
    if (Object.keys(clientErrors).length > 0) {
      showFieldErrors(clientErrors);
      return;
    }
    setErrors({});
    submitting.current = true;
    mutation.mutate(values);
  }

  function field(name: TextField) {
    return {
      name,
      value: values[name],
      onChange: handleChange,
      inputRef: refs[name],
      errors: errors[name],
    };
  }

  return (
    <AuthCard
      title="새로운 여정의 시작"
      subtitle="나만의 영화 기록을 시작해보세요"
      footer={
        <p>
          이미 계정이 있으신가요? <Link to="/auth/login">로그인</Link>
        </p>
      }
    >
      <title>회원가입 — 무라벨</title>
      <Announcer urgency="assertive" message={submitError} />
      {submitError && <FormMessage tone="error">{submitError}</FormMessage>}
      <form className={styles.form} noValidate onSubmit={handleSubmit}>
        <FormField
          label="아이디"
          type="text"
          autoComplete="username"
          autoCapitalize="none"
          spellCheck={false}
          placeholder="사용할 아이디를 입력하세요"
          hint={`${SIGNUP_LIMITS.usernameMin}~${SIGNUP_LIMITS.usernameMax}자`}
          {...field('username')}
        />
        <FormField
          label="비밀번호"
          type="password"
          autoComplete="new-password"
          placeholder="비밀번호를 입력하세요"
          hint={`${SIGNUP_LIMITS.passwordMin}~${SIGNUP_LIMITS.passwordMax}자`}
          {...field('password')}
        />
        <FormField
          label="비밀번호 확인"
          type="password"
          autoComplete="new-password"
          placeholder="비밀번호를 다시 입력하세요"
          {...field('passwordConfirm')}
        />
        <AgeConfirmField
          checked={values.ageConfirmed}
          onChange={(checked) => {
            update('ageConfirmed', checked);
          }}
          errors={errors.ageConfirmed}
          inputRef={ageRef}
        />
        <Button type="submit" variant="primary" loading={mutation.isPending || mutation.isSuccess}>
          회원가입
        </Button>
      </form>
    </AuthCard>
  );
}
