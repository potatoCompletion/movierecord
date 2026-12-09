import { useId, type InputHTMLAttributes, type Ref } from 'react';
import styles from './FormField.module.css';

interface FormFieldProps extends Omit<InputHTMLAttributes<HTMLInputElement>, 'id' | 'className'> {
  label: string;
  /** 필드 아래에 문장으로 보이는 오류. 있으면 aria-invalid 와 aria-describedby 로 입력란에 연결한다. */
  errors?: readonly string[] | undefined;
  /** 오류가 없을 때 보이는 도움말. */
  hint?: string;
  inputRef?: Ref<HTMLInputElement>;
}

/**
 * 레이블 + 입력 + 오류(design-direction 3-2 FormField). 레이블은 고딕 caption 600, 오류는 필드 아래 문장형.
 * 오류 문구는 aria-describedby 로 입력란에 연결해 포커스를 옮기면 함께 읽힌다.
 */
export function FormField({ label, errors, hint, inputRef, ...inputProps }: FormFieldProps) {
  const id = useId();
  const errorId = `${id}-error`;
  const hintId = `${id}-hint`;
  const hasErrors = errors !== undefined && errors.length > 0;
  const describedBy = hasErrors ? errorId : hint ? hintId : undefined;

  return (
    <div className={styles.field}>
      <label className={styles.label} htmlFor={id}>
        {label}
      </label>
      <input
        {...inputProps}
        ref={inputRef}
        id={id}
        className={styles.input}
        aria-invalid={hasErrors || undefined}
        aria-describedby={describedBy}
      />
      {hasErrors ? (
        <ul id={errorId} className={styles.errors}>
          {errors.map((message) => (
            <li key={message}>{message}</li>
          ))}
        </ul>
      ) : (
        hint && (
          <p id={hintId} className={styles.hint}>
            {hint}
          </p>
        )
      )}
    </div>
  );
}
