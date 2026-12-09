import type { ReactNode } from 'react';
import styles from './AuthCard.module.css';

interface AuthCardProps {
  title: string;
  subtitle: string;
  children: ReactNode;
  footer?: ReactNode;
}

/**
 * 로그인·회원가입 카드(design-direction 3-4 AuthCard). 인증 카드는 중앙 정렬을 쓰는 몇 안 되는 자리다(2-6).
 * 위쪽 필름 퍼포레이션 띠는 서버 화면(auth.css 의 film-strip)을 이어받은 장식이라 스크린리더에서 숨긴다.
 */
export function AuthCard({ title, subtitle, children, footer }: AuthCardProps) {
  return (
    <section className={styles.scene} aria-labelledby="auth-title">
      <div className={styles.card}>
        <div className={styles.perforation} aria-hidden="true" />
        <header className={styles.header}>
          <h1 id="auth-title" className={styles.title}>
            {title}
          </h1>
          <p className={styles.subtitle}>{subtitle}</p>
        </header>
        <div className={styles.body}>{children}</div>
        {footer && <footer className={styles.footer}>{footer}</footer>}
      </div>
    </section>
  );
}
