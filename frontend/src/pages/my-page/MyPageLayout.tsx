import { matchPath, Outlet, useLocation } from 'react-router';
import { TabLinks } from '../../components/TabLinks/TabLinks';
import styles from './MyPage.module.css';

const SECTIONS = [
  { to: '/my-page', label: '통계' },
  { to: '/my-page/records', label: '내 기록' },
  { to: '/my-page/profile', label: '내 정보 수정' },
] as const;

/** 마이페이지 세 화면의 틀. 관리자 페이지와 로그아웃은 헤더에 있어 여기 두지 않는다. */
export function MyPageLayout() {
  const { pathname } = useLocation();
  return (
    <div className={styles.page}>
      <TabLinks
        label="마이페이지"
        links={SECTIONS.map((section) => ({ ...section, current: matchPath(section.to, pathname) !== null }))}
      />
      <Outlet />
    </div>
  );
}
