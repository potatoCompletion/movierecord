import type { ReactNode } from 'react';
import styles from './ErrorState.module.css';

interface ErrorStateProps {
  /** 큰 숫자로 보이는 HTTP 상태(404, 503). 사용자에게 의미가 없는 경우는 생략한다. */
  status?: number;
  title: string;
  description: ReactNode;
  actions?: ReactNode;
}

/**
 * 페이지 단위 오류. 무엇이 실패했고 무엇을 하면 되는지 문장으로 말한다.
 * 화면 내용이 통째로 오류로 바뀌므로 role="alert" 로 스크린리더에 바로 알린다.
 */
export function ErrorState({ status, title, description, actions }: ErrorStateProps) {
  return (
    <section className={styles.root} role="alert" aria-labelledby="error-title">
      {status !== undefined && (
        <p className={styles.status} aria-hidden="true">
          {status}
        </p>
      )}
      <h1 id="error-title" className={styles.title}>
        {title}
      </h1>
      <p className={styles.description}>{description}</p>
      {actions && <div className={styles.actions}>{actions}</div>}
    </section>
  );
}
