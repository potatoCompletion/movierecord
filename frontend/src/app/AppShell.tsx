import { Outlet, ScrollRestoration } from 'react-router';
import { SiteFooter } from '../components/SiteFooter/SiteFooter';
import { SiteHeader } from '../components/SiteHeader/SiteHeader';
import styles from './AppShell.module.css';

export function AppShell() {
  return (
    <div className={styles.shell}>
      <a className={styles.skipLink} href="#main">
        본문으로 건너뛰기
      </a>
      <SiteHeader />
      <main id="main" className={styles.main} tabIndex={-1}>
        <Outlet />
      </main>
      <SiteFooter />
      {/* 새 화면은 맨 위에서 시작하고, 뒤로·앞으로 가면 보던 위치로 돌아간다. */}
      <ScrollRestoration />
    </div>
  );
}
