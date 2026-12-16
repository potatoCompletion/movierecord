import type { ButtonHTMLAttributes, Ref } from 'react';
import { Link, type LinkProps } from 'react-router';
import styles from './Button.module.css';

/** danger: 되돌릴 수 없는 동작(삭제). */
type Variant = 'primary' | 'secondary' | 'danger';

interface ButtonProps extends ButtonHTMLAttributes<HTMLButtonElement> {
  variant?: Variant;
  ref?: Ref<HTMLButtonElement>;
  /** 진행 중이면 라벨은 그대로 두고 스피너를 붙인 뒤 비활성화한다. */
  loading?: boolean;
}

export function Button({ variant = 'secondary', loading = false, disabled, children, type = 'button', ...rest }: ButtonProps) {
  return (
    <button
      {...rest}
      type={type}
      className={styles.button}
      data-variant={variant}
      disabled={disabled ?? loading}
      aria-busy={loading || undefined}
    >
      {loading && <span className={styles.spinner} aria-hidden="true" />}
      {children}
    </button>
  );
}

interface ButtonRouterLinkProps extends LinkProps {
  variant?: Variant;
}

/** 버튼 모양의 라우터 링크. SPA 라우트(router.tsx)로 갈 때 쓴다. 페이지를 다시 받지 않는다. */
export function ButtonRouterLink({ variant = 'secondary', children, ...rest }: ButtonRouterLinkProps) {
  return (
    <Link {...rest} className={styles.button} data-variant={variant}>
      {children}
    </Link>
  );
}
