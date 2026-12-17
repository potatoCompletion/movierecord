import { Link } from 'react-router';
import styles from './TabLinks.module.css';

export interface TabLink {
  to: string;
  label: string;
  /** 지금 보고 있는 화면 */
  current: boolean;
}

/**
 * 탭 모양의 링크 묶음(마이페이지, 회원 관리). 각각 주소가 있는 화면이라 ARIA tablist 가 아니라 링크(nav)로 만들고, 지금 화면은
 * aria-current="page" 로 알린다.
 */
export function TabLinks({ label, links }: { label: string; links: readonly TabLink[] }) {
  return (
    <nav aria-label={label}>
      <ul className={styles.tabs}>
        {links.map(({ to, label: text, current }) => (
          <li key={to}>
            <Link className={styles.tab} to={to} aria-current={current ? 'page' : undefined}>
              {text}
            </Link>
          </li>
        ))}
      </ul>
    </nav>
  );
}
