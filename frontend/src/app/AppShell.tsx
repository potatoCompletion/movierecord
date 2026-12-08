import { Outlet } from 'react-router';
import styles from './AppShell.module.css';

export function AppShell() {
  return (
    <div className={styles.shell}>
      <a className={styles.skipLink} href="#main">
        본문으로 건너뛰기
      </a>
      <header className={styles.header}>
        <div className={styles.headerInner}>
          {/* 홈은 아직 서버 렌더링 화면이다. */}
          <a className={styles.wordmark} href="/">
            무라벨
          </a>
        </div>
      </header>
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
