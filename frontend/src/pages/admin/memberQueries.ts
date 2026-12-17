import { useMutation, useQuery, useQueryClient, type QueryClient } from '@tanstack/react-query';
import { useRef } from 'react';
import { approveUser, getListAdminUsersQueryKey, listAdminUsers, restoreUser, withdrawUser } from '../../api/generated/admin/admin';
import type { AdminUser, CurrentUser, ListAdminUsersParams } from '../../api/generated/model';
import { ApiError, isApiError, problemCode } from '../../api/http';
import { confirmSameUser } from '../../auth/confirmSameUser';
import { confirmSession, currentUserQueryKey } from '../../auth/session';
import { actionFailure, isStaleMember, MEMBER_MESSAGES, type MemberNotice } from './memberMessages';
import { memberName, type MemberView } from './memberModel';

/** 회원 목록은 status 없이 한 번에 받아 화면에서 승인 대기와 활성으로 나눈다. */
const LIST_PARAMS: Readonly<Record<MemberView, ListAdminUsersParams | undefined>> = {
  members: undefined,
  withdrawn: { status: ['WITHDRAWN'] },
};

function cachedUser(queryClient: QueryClient): CurrentUser | null | undefined {
  return queryClient.getQueryData<CurrentUser | null>(currentUserQueryKey);
}

/** 목록을 부르기 직전의 확인. 그사이 로그아웃했거나 다른 사용자·일반 사용자가 됐으면 회원 API 를 부르지 않는다. */
async function confirmAdmin(queryClient: QueryClient, adminId: number): Promise<void> {
  if (cachedUser(queryClient)) await confirmSession(queryClient);
  else await confirmSameUser(queryClient, adminId);
  const user = cachedUser(queryClient);
  if (user?.id !== adminId) throw new ApiError(401, undefined);
  if (user.role !== 'ADMIN') throw new ApiError(403, undefined);
}

/** 역할이 바뀌었다. 헤더의 관리자 링크와 화면의 문이 지금 역할을 따르게 한다. */
function recheckCurrentUser(queryClient: QueryClient): void {
  void queryClient.invalidateQueries({ queryKey: currentUserQueryKey });
}

/**
 * 회원 목록. 쿼리 키에 관리자 id 를 넣어 다른 사용자에게 캐시가 보이지 않게 하고, 개인정보라 화면을 떠나면 캐시에서 바로 지운다.
 */
export function useMembers(adminId: number, view: MemberView, enabled: boolean) {
  const queryClient = useQueryClient();
  const params = LIST_PARAMS[view];
  return useQuery({
    queryKey: [...getListAdminUsersQueryKey(params), { viewer: adminId }],
    queryFn: async ({ signal }) => {
      await confirmAdmin(queryClient, adminId);
      try {
        return await listAdminUsers(params, { signal });
      } catch (error) {
        if (problemCode(error) === 'FORBIDDEN') recheckCurrentUser(queryClient);
        throw error;
      }
    },
    enabled,
    gcTime: 0,
  });
}

export type MemberAction = 'approve' | 'withdraw' | 'restore';

const REQUESTS: Readonly<Record<MemberAction, (userId: number) => Promise<AdminUser>>> = {
  approve: approveUser,
  withdraw: withdrawUser,
  restore: restoreUser,
};

const DONE_MESSAGES = {
  approve: MEMBER_MESSAGES.approved,
  withdraw: MEMBER_MESSAGES.withdrawn,
  restore: MEMBER_MESSAGES.restored,
} as const satisfies Record<MemberAction, (name: string) => string>;

export interface MemberActionOptions {
  action: MemberAction;
  member: AdminUser;
  adminId: number;
  /** 이 회원에게 더 할 일이 없다(처리했거나, 이미 처리됐거나, 보내지 않기로 했다). */
  onFinished: (notice: MemberNotice) => void;
  /** 관리자가 아니게 됐다. */
  onForbidden: () => void;
  /** 처리하지 못했다. 다시 할 수 있다. */
  onFailed?: (error: unknown) => void;
}

/**
 * 회원 한 명의 상태를 바꾼다. 미리 바꿔 그리지 않고, 끝나면 목록을 다시 받는다. 목록을 다시 받을 때까지 처리 중으로 두어 처리한
 * 회원을 또 누르지 않게 한다. 실패해도 자동으로 다시 보내지 않는다.
 */
export function useMemberAction({ action, member, adminId, onFinished, onForbidden, onFailed }: MemberActionOptions) {
  const queryClient = useQueryClient();
  // 같은 렌더 안의 연속 클릭은 isPending 이 아직 false 라 ref 로 막는다.
  const sending = useRef(false);
  const refreshMembers = () => queryClient.invalidateQueries({ queryKey: getListAdminUsersQueryKey() });

  const mutation = useMutation({
    networkMode: 'always',
    retry: false,
    // 응답(회원 정보)은 쓰지 않으므로 돌려주지 않는다(mutation 캐시에 남지 않게).
    mutationFn: async () => {
      await confirmSameUser(queryClient, adminId);
      await REQUESTS[action](member.id);
    },
    onSuccess: () => {
      onFinished({ tone: 'success', message: DONE_MESSAGES[action](memberName(member)) });
      return refreshMembers();
    },
    onError: (error) => {
      if (problemCode(error) === 'FORBIDDEN') {
        onForbidden();
        recheckCurrentUser(queryClient);
        return undefined;
      }
      if (isStaleMember(error)) {
        onFinished({ tone: 'info', message: MEMBER_MESSAGES.stale });
        return refreshMembers();
      }
      const user = cachedUser(queryClient);
      if (isApiError(error) && error.status === 401 && user && user.id !== adminId) {
        onFinished({ tone: 'error', message: MEMBER_MESSAGES.otherUser });
        return undefined;
      }
      // 목록의 "본인" 표시가 지금 로그인과 다르다는 뜻이다.
      if (problemCode(error) === 'CANNOT_WITHDRAW_SELF') {
        recheckCurrentUser(queryClient);
        void refreshMembers();
      }
      onFailed?.(error);
      return undefined;
    },
    onSettled: () => {
      sending.current = false;
    },
  });

  return {
    pending: mutation.isPending,
    error: mutation.error,
    start: () => {
      if (sending.current) return;
      sending.current = true;
      mutation.mutate();
    },
  };
}

/** 확인 창 없이 처리하는 곳(승인)의 오류 안내. */
export function failureNotice(error: unknown): MemberNotice {
  const { message, next } = actionFailure(error);
  return { tone: 'error', message, login: next === 'login' };
}
