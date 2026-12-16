import styles from './FormField.module.css';

interface FieldErrorsProps {
  /** 입력란이 aria-describedby 로 가리킬 id */
  id: string;
  errors: readonly string[] | undefined;
}

/** 필드 아래의 문장형 오류. 없으면 그리지 않는다. */
export function FieldErrors({ id, errors }: FieldErrorsProps) {
  if (!errors || errors.length === 0) return null;
  return (
    <ul id={id} className={styles.errors}>
      {errors.map((message) => (
        <li key={message}>{message}</li>
      ))}
    </ul>
  );
}
