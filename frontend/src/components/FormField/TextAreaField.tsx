import { useId, type ReactNode, type TextareaHTMLAttributes } from 'react';
import { FieldErrors } from './FieldErrors';
import styles from './FormField.module.css';

interface TextAreaFieldProps extends Omit<TextareaHTMLAttributes<HTMLTextAreaElement>, 'id' | 'className' | 'value' | 'maxLength'> {
  label: ReactNode;
  value: string;
  /** 글자 수 한도. 넘겨도 입력을 자르지 않고 글자 수로 알린다(붙여 넣은 글이 말없이 잘리지 않게). */
  limit: number;
  errors?: readonly string[] | undefined;
}

/** 한도의 이 비율부터 글자 수를 강조한다(design-direction 3-2 TextArea). */
const NEAR_LIMIT_RATIO = 0.9;

/**
 * 여러 줄 입력과 글자 수. 글자 수는 서버의 @Size(Java 문자열 길이)와 같은 UTF-16 단위(length)로 센다.
 * 입력할 때마다 읽히지 않도록 라이브 영역으로 두지 않고, 입력란의 설명으로만 연결한다.
 */
export function TextAreaField({ label, value, limit, errors, ...textareaProps }: TextAreaFieldProps) {
  const id = useId();
  const errorId = `${id}-error`;
  const countId = `${id}-count`;
  const hasErrors = errors !== undefined && errors.length > 0;
  const level = value.length > limit ? 'over' : value.length >= limit * NEAR_LIMIT_RATIO ? 'near' : undefined;

  return (
    <div className={styles.field}>
      <label className={styles.label} htmlFor={id}>
        {label}
      </label>
      <textarea
        {...textareaProps}
        id={id}
        className={`${styles.input} ${styles.textarea}`}
        value={value}
        aria-invalid={hasErrors || undefined}
        aria-describedby={hasErrors ? `${errorId} ${countId}` : countId}
      />
      <div className={styles.belowText}>
        <FieldErrors id={errorId} errors={errors} />
        <p id={countId} className={styles.count} data-level={level}>
          <span className="visually-hidden">{`${String(limit)}자 중 ${String(value.length)}자`}</span>
          <span aria-hidden="true">{`${String(value.length)}/${String(limit)}`}</span>
        </p>
      </div>
    </div>
  );
}
