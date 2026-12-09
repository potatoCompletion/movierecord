import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useLocation } from 'react-router';
import { logout } from '../../api/generated/auth/auth';
import { currentUserQueryKey, useCurrentUser } from '../../auth/session';
import { browserNavigation } from '../../lib/navigation';
import { Button, ButtonLink } from '../Button/Button';
import styles from './SiteHeader.module.css';

/**
 * 헤더의 계정 영역. 서버 헤더와 같은 항목을 둔다.
 *
 * - 비로그인: 로그인 링크(SPA 로그인 화면).
 * - 로그인: 닉네임, 마이페이지, 관리자 페이지(ADMIN 만), 로그아웃. 마이페이지·관리자는 서버 렌더링이라 일반 <a> 다.
 * - 확인 중: 자리만 잡아 둔다(로그인 사용자에게 "로그인" 링크가 잠깐 보이지 않게).
 * - /api/me 가 실패하면(5xx 등) 상태를 모르므로 로그인 링크를 둔다. 포커스를 돌려받으면 다시 확인한다.
 */
export function HeaderAccount() {
  const { data: user, isPending } = useCurrentUser();

  if (isPending) return <div className={styles.account} aria-hidden="true" />;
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
      <a className={styles.accountLink} href="/my-page">
        마이페이지
      </a>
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
  return <ButtonLink href={href}>로그인</ButtonLink>;
}

/**
 * POST /api/auth/logout 이 성공해야(서버가 리프레시 토큰을 폐기하고 쿠키를 지움) 로그아웃된 것으로 본다.
 * 실패하면 쿠키가 남아 있으므로 로그아웃된 척하지 않고 오류를 알린다.
 */
function LogoutButton() {
  const queryClient = useQueryClient();
  const mutation = useMutation({
    mutationFn: () => logout(),
    onSuccess: async () => {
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
          mutation.mutate();
        }}
      >
        로그아웃
      </Button>
      <p className={styles.accountError} role="alert">
        {mutation.isError ? '로그아웃하지 못했어요. 잠시 후 다시 시도해 주세요.' : ''}
      </p>
    </>
  );
}
