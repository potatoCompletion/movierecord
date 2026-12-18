import { useMutation } from '@tanstack/react-query';
import { useRef, useState, type SubmitEvent } from 'react';
import { Link, useNavigate } from 'react-router';
import { socialSignup } from '../../api/generated/auth/auth';
import { problemCode } from '../../api/http';
import { Announcer } from '../../components/Announcer/Announcer';
import { AuthCard } from '../../components/AuthCard/AuthCard';
import { Button } from '../../components/Button/Button';
import { FormMessage } from '../../components/FormMessage/FormMessage';
import { fieldErrorsFrom } from '../../lib/fieldErrors';
import { useFocusAfterRender } from '../../lib/useFocusAfterRender';
import { AgeConfirmField } from './AgeConfirmField';
import { SIGNUP_MESSAGES } from './signupRules';
import styles from './AuthPages.module.css';

export const SOCIAL_SIGNUP_MESSAGES = {
  intro: '소셜 계정으로 가입을 마무리해요. 이름과 이메일은 받지 않아요.',
  expired: '가입 확인 시간이 지났어요. 소셜 로그인을 다시 해주세요.',
  exists: '이미 가입한 소셜 계정이에요. 로그인 화면에서 소셜 로그인을 해주세요.',
  failed: '가입하지 못했습니다. 잠시 후 다시 시도해주세요.',
} as const;

const FIELDS = ['ageConfirmed'] as const;

/**
 * 소셜 첫 가입의 만 14세 확인. 소셜 로그인 콜백은 처음 온 사용자의 계정을 만들지 않고 서명 쿠키(SOCIAL_SIGNUP, HttpOnly)만 남겨
 * 이 화면으로 보낸다. 체크해서 보내면 서버가 쿠키를 확인해 승인 대기 계정을 만든다. 화면은 쿠키를 읽지 못한다(서버가 판단한다).
 */
export function SocialSignupConfirm() {
  const navigate = useNavigate();
  const [ageConfirmed, setAgeConfirmed] = useState(false);
  const [ageErrors, setAgeErrors] = useState<string[] | undefined>(undefined);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const checkboxRef = useRef<HTMLInputElement>(null);
  const submitting = useRef(false);
  const focusAfterRender = useFocusAfterRender();

  function showAgeError(messages: string[]) {
    setAgeErrors(messages);
    focusAfterRender(() => checkboxRef.current);
  }

  const mutation = useMutation({
    mutationFn: () => socialSignup({ ageConfirmed: true }),
    onSuccess: () => {
      void navigate('/auth/login?signup=success');
    },
    onError: (error) => {
      submitting.current = false;
      const serverErrors = fieldErrorsFrom(error, FIELDS);
      if (serverErrors?.ageConfirmed) {
        showAgeError(serverErrors.ageConfirmed);
        return;
      }
      switch (problemCode(error)) {
        case 'SOCIAL_SIGNUP_EXPIRED':
          setSubmitError(SOCIAL_SIGNUP_MESSAGES.expired);
          return;
        case 'SOCIAL_ACCOUNT_EXISTS':
          setSubmitError(SOCIAL_SIGNUP_MESSAGES.exists);
          return;
        default:
          setSubmitError(SOCIAL_SIGNUP_MESSAGES.failed);
      }
    },
  });

  function handleSubmit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault();
    if (submitting.current) return;
    setSubmitError(null);
    if (!ageConfirmed) {
      showAgeError([SIGNUP_MESSAGES.ageRequired]);
      return;
    }
    submitting.current = true;
    mutation.mutate();
  }

  return (
    <AuthCard
      title="새로운 여정의 시작"
      subtitle={SOCIAL_SIGNUP_MESSAGES.intro}
      footer={
        <p>
          이미 계정이 있으신가요? <Link to="/auth/login">로그인</Link>
        </p>
      }
    >
      <title>소셜 회원가입 — 무라벨</title>
      <Announcer urgency="assertive" message={submitError} />
      {submitError && <FormMessage tone="error">{submitError}</FormMessage>}
      <form className={styles.form} noValidate onSubmit={handleSubmit}>
        <AgeConfirmField
          checked={ageConfirmed}
          onChange={(checked) => {
            setAgeConfirmed(checked);
            setAgeErrors(undefined);
          }}
          errors={ageErrors}
          inputRef={checkboxRef}
        />
        <Button type="submit" variant="primary" loading={mutation.isPending || mutation.isSuccess}>
          가입 신청
        </Button>
      </form>
    </AuthCard>
  );
}
