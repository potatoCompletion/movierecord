import { Outlet } from 'react-router';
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
      <footer className={styles.footer}>
        <div className={styles.footerInner}>
          <p>이 서비스는 TMDB API를 사용하지만 TMDB의 보증이나 인증을 받지 않았습니다.</p>
        </div>
      </footer>
    </div>
  );
}
