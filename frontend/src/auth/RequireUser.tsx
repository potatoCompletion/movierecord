import { useState, type ReactNode } from 'react';
import { Navigate, useLocation } from 'react-router';
import type { CurrentUser } from '../api/generated/model';
import { Button } from '../components/Button/Button';
import { ErrorState } from '../components/ErrorState/ErrorState';
import { loginHrefReturningTo } from '../lib/contentLinks';
import { useCurrentUser } from './session';

interface RequireUserProps {
  /** 로그인 확인이 끝나기 전의 자리 */
  pending: ReactNode;
  /**
   * 화면을 연 뒤 로그인이 만료됐을 때. 기본은 로그인 화면으로 보낸다. true 면 화면을 옮기지 않고 children 에 expired 로 알린다
   * (입력하던 내용을 잃지 않게).
   */
  keepWhenExpired?: boolean;
  children: (user: CurrentUser, expired: boolean) => ReactNode;
}

/**
 * 로그인한 사용자에게만 화면을 연다. 비로그인이 확정되면 지금 주소(쿼리 포함)를 next 로 붙여 로그인 화면으로 보낸다.
 * 확인에 실패하면(429·네트워크·5xx) 로그인 상태를 모르므로 보내지 않고 다시 시도하게 한다.
 */
export function RequireUser({ pending, keepWhenExpired = false, children }: RequireUserProps) {
  const location = useLocation();
  const { data: user, isError, isFetching, refetch } = useCurrentUser();
  const [lastUser, setLastUser] = useState<CurrentUser | null>(null);
  if (user && user !== lastUser) setLastUser(user);

  if (user) return children(user, false);
  if (user === null) {
    if (keepWhenExpired && lastUser) return children(lastUser, true);
    return <Navigate to={loginHrefReturningTo(location.pathname + location.search)} replace />;
  }
  if (!isError) return pending;
  return (
    <>
      <title>로그인 상태를 확인하지 못했어요 — 무라벨</title>
      <ErrorState
        title="로그인 상태를 확인하지 못했어요"
        description="네트워크에 연결되어 있는지 확인한 뒤 다시 시도해 주세요."
        actions={
          <Button
            variant="primary"
            loading={isFetching}
            onClick={() => {
              void refetch();
            }}
          >
            다시 시도
          </Button>
        }
      />
    </>
  );
}
