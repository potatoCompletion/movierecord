import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { Link, useLocation } from 'react-router';
import { logout } from '../../api/generated/auth/auth';
import { logoutViaServerFallback } from '../../api/http';
import { currentUserQueryKey, useCurrentUser } from '../../auth/session';
import { clearAllDrafts } from '../../lib/draftStorage';
import { browserNavigation } from '../../lib/navigation';
import { Button, ButtonRouterLink } from '../Button/Button';
import styles from './SiteHeader.module.css';

/**
 * 헤더의 계정 영역. 서버 헤더와 같은 항목을 둔다.
 *
 * - 비로그인: 로그인 링크(SPA 로그인 화면, 라우터 이동).
 * - 로그인: 닉네임, 마이페이지, 관리자 페이지(ADMIN 만), 로그아웃. 관리자 페이지는 서버 렌더링이라 일반 <a> 다.
 * - 확인 중: 자리만 잡아 둔다(로그인 사용자에게 "로그인" 링크가 잠깐 보이지 않게).
 * - /api/me 가 실패하면(429·5xx 등) 로그인 상태를 모르므로 아무것도 두지 않는다. 로그인한 사용자에게 "로그인" 링크를 보이면
 *   로그아웃된 것처럼 보이기 때문이다. 포커스를 돌려받으면 다시 확인한다.
 */
export function HeaderAccount() {
  const { data: user, isPending, isError } = useCurrentUser();

  if (isPending || (isError && user === undefined)) return <div className={styles.account} aria-hidden="true" />;
  if (!user) {
    return (
      <div className={styles.account}>
        <LoginLink />
      </div>
    );
  }

  return (
    <div className={styles.account}>
      <span className={styles.nickname}>
        <span className="visually-hidden">로그인한 사용자 </span>
        {user.nickname}
      </span>
      <Link className={`${styles.accountLink} ${styles.accountLinkDuplicate}`} to="/my-page">
        마이페이지
      </Link>
      {user.role === 'ADMIN' && (
        <a className={styles.accountLink} href="/admin/members">
          관리자 페이지
        </a>
      )}
      <LogoutButton />
    </div>
  );
}

/** 로그인 화면에서 다시 로그인 화면으로 가는 링크는 두지 않는다(같은 화면). 다른 SPA 화면에서는 돌아올 경로를 next 로 넘긴다. */
function LoginLink() {
  const location = useLocation();
  if (location.pathname === '/auth/login') return null;
  const here = location.pathname + location.search;
  const href = location.pathname.startsWith('/auth/') ? '/auth/login' : `/auth/login?next=${encodeURIComponent(here)}`;
  return <ButtonRouterLink to={href}>로그인</ButtonRouterLink>;
}

export const LOGOUT_MESSAGES = {
  failed: '로그아웃하지 못했어요. 잠시 후 다시 시도해 주세요.',
  failedAgain: '로그아웃하지 못했어요. 페이지를 새로고침한 뒤 다시 시도해 주세요.',
} as const;

/**
 * POST /api/auth/logout 이 성공해야(서버가 리프레시 토큰을 폐기하고 쿠키를 지움) 로그아웃된 것으로 본다.
 * 실패하면 쿠키가 남아 있으므로 로그아웃된 척하지 않고 오류를 알린다.
 * 두 번째 실패부터는 서버 렌더링 화면의 대체 경로(POST /auth/logout)를 부른다. 서버는 쿠키를 지우고, 액세스 토큰의 로그인 id 로
 * 그 로그인의 리프레시 토큰도 폐기한다(logout.js 의 대체 경로와 같음). 그것도 실패하면 새로고침을 안내한다.
 */
function LogoutButton() {
  const queryClient = useQueryClient();
  const [failures, setFailures] = useState(0);
  const mutation = useMutation({
    mutationFn: async (previousFailures: number) => {
      try {
        await logout();
      } catch (error) {
        if (previousFailures >= 1 && (await logoutViaServerFallback())) return;
        throw error;
      }
    },
    onError: () => {
      setFailures((count) => count + 1);
    },
    onSuccess: async () => {
      // 같은 기기를 쓰는 다른 사람에게 쓰던 글이 남지 않게 한다.
      clearAllDrafts();
      await queryClient.invalidateQueries({ queryKey: currentUserQueryKey, refetchType: 'none' });
      queryClient.setQueryData(currentUserQueryKey, null);
      browserNavigation.assign('/');
    },
  });

  return (
    <>
      <Button
        variant="secondary"
        loading={mutation.isPending || mutation.isSuccess}
        onClick={() => {
          mutation.mutate(failures);
        }}
      >
        로그아웃
      </Button>
      <p className={styles.accountError} role="alert">
        {mutation.isError ? (failures >= 2 ? LOGOUT_MESSAGES.failedAgain : LOGOUT_MESSAGES.failed) : ''}
      </p>
    </>
  );
}
