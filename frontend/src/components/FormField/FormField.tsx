import { useId, type InputHTMLAttributes, type ReactNode, type Ref } from 'react';
import { FieldErrors } from './FieldErrors';
import styles from './FormField.module.css';

interface FormFieldProps extends Omit<InputHTMLAttributes<HTMLInputElement>, 'id' | 'className'> {
  label: ReactNode;
  /** 필드 아래에 문장으로 보이는 오류. 있으면 aria-invalid 와 aria-describedby 로 입력란에 연결한다. */
  errors?: readonly string[] | undefined;
  /** 오류가 없을 때 보이는 확인 결과(닉네임을 쓸 수 있음 등). 도움말 대신 보인다. */
  success?: string | undefined;
  /** 오류가 없을 때 보이는 도움말. */
  hint?: string;
  /** 입력란 오른쪽의 버튼(중복 확인 등) */
  action?: ReactNode;
  inputRef?: Ref<HTMLInputElement>;
}

/**
 * 레이블 + 입력 + 오류(design-direction 3-2 FormField). 레이블은 고딕 caption 600, 오류는 필드 아래 문장형.
 * 오류 문구는 aria-describedby 로 입력란에 연결해 포커스를 옮기면 함께 읽힌다.
 */
export function FormField({ label, errors, success, hint, action, inputRef, ...inputProps }: FormFieldProps) {
  const id = useId();
  const errorId = `${id}-error`;
  const hintId = `${id}-hint`;
  const hasErrors = errors !== undefined && errors.length > 0;
  const note = success ?? hint;
  const describedBy = hasErrors ? errorId : note ? hintId : undefined;
  const input = (
    <input
      {...inputProps}
      ref={inputRef}
      id={id}
      className={styles.input}
      aria-invalid={hasErrors || undefined}
      aria-describedby={describedBy}
    />
  );

  return (
    <div className={styles.field}>
      <label className={styles.label} htmlFor={id}>
        {label}
      </label>
      {action ? (
        <div className={styles.inputRow}>
          {input}
          {action}
        </div>
      ) : (
        input
      )}
      {hasErrors ? (
        <FieldErrors id={errorId} errors={errors} />
      ) : (
        note && (
          <p id={hintId} className={styles.hint} data-success={success !== undefined || undefined}>
            {note}
          </p>
        )
      )}
    </div>
  );
}
