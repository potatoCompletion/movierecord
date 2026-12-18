import { useId, type Ref } from 'react';
import { FieldErrors } from '../../components/FormField/FieldErrors';
import styles from './AuthPages.module.css';

/** 만 14세 미만 가입 제한 안내. 체크박스 아래에 늘 보인다. */
export const AGE_NOTICE = '만 14세 미만은 가입할 수 없어요.';

interface AgeConfirmFieldProps {
  checked: boolean;
  onChange: (checked: boolean) => void;
  errors?: readonly string[] | undefined;
  inputRef?: Ref<HTMLInputElement>;
}

/**
 * "만 14세 이상입니다" 확인 체크박스. 체크해야 가입할 수 있다. 화면 검사는 즉시 피드백용이고 서버(SignupForm, SocialSignupForm)가
 * 다시 검사한다. 오류는 aria-describedby 로 체크박스에 연결한다.
 */
export function AgeConfirmField({ checked, onChange, errors, inputRef }: AgeConfirmFieldProps) {
  const id = useId();
  const noticeId = `${id}-notice`;
  const errorId = `${id}-error`;
  const hasErrors = errors !== undefined && errors.length > 0;

  return (
    <div className={styles.ageConfirm}>
      <label className={styles.checkboxLabel} htmlFor={id}>
        <input
          ref={inputRef}
          id={id}
          type="checkbox"
          name="ageConfirmed"
          checked={checked}
          onChange={(event) => {
            onChange(event.target.checked);
          }}
          aria-invalid={hasErrors || undefined}
          aria-describedby={hasErrors ? `${errorId} ${noticeId}` : noticeId}
        />
        만 14세 이상입니다
      </label>
      <p id={noticeId} className={styles.checkboxNote}>
        {AGE_NOTICE}
      </p>
      <FieldErrors id={errorId} errors={errors} />
    </div>
  );
}
