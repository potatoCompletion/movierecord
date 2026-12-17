import { NavLink, Outlet } from 'react-router';
import styles from './MyPage.module.css';

const SECTIONS = [
  { to: '/my-page', label: '통계' },
  { to: '/my-page/records', label: '내 기록' },
  { to: '/my-page/profile', label: '내 정보 수정' },
] as const;

/**
 * 마이페이지 세 화면의 틀. 탭 모양이지만 각각 주소가 있는 화면이라 링크(nav)로 만든다. 지금 화면의 aria-current="page" 는 NavLink 가
 * 붙인다. 관리자 페이지와 로그아웃은 헤더에 있어 여기 두지 않는다.
 */
export function MyPageLayout() {
  return (
    <div className={styles.page}>
      <nav aria-label="마이페이지">
        <ul className={styles.tabs}>
          {SECTIONS.map(({ to, label }) => (
            <li key={to}>
              <NavLink className={styles.tab} to={to} end>
                {label}
              </NavLink>
            </li>
          ))}
        </ul>
      </nav>
      <Outlet />
    </div>
  );
}
