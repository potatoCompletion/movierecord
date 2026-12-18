import { isApiError, problemCode } from '../../api/http';
import { NotSentError } from '../../auth/confirmSameUser';
import type { ConfirmFailure } from '../../components/ConfirmDialog/ConfirmDialog';

export const MEMBER_MESSAGES = {
  approved: (name: string) => `${name} 님의 가입을 승인했어요`,
  suspended: (name: string) => `${name} 님의 이용을 정지했어요`,
  restored: (name: string) => `${name} 님을 복구했어요`,
  stale: '이미 처리됐거나 없는 회원이에요. 목록을 새로 불러올게요.',
  otherUser: '그사이 다른 계정으로 로그인되어 처리하지 않았어요.',
  self: '본인 계정은 이용 정지할 수 없어요.',
  expired: '로그인이 만료됐어요. 다시 로그인하면 이 화면으로 돌아와요.',
  rejected: '요청을 확인하지 못했어요. 페이지를 새로고침한 뒤 다시 시도해 주세요.',
  rateLimited: '요청이 너무 많아요. 잠시 뒤에 다시 시도해 주세요.',
  network: '네트워크에 연결되어 있는지 확인한 뒤 다시 시도해 주세요.',
  failed: '처리하지 못했어요. 잠시 뒤에 다시 시도해 주세요.',
} as const;

/** 처리 결과나 오류를 알리는 화면 아래의 안내. */
export interface MemberNotice {
  tone: 'success' | 'info' | 'error';
  message: string;
  /** 로그인 화면으로 가는 링크를 함께 둔다. */
  login?: boolean;
}

export const EXPIRED_NOTICE: MemberNotice = { tone: 'error', message: MEMBER_MESSAGES.expired, login: true };

const STALE_CODES = new Set(['INVALID_STATUS_TRANSITION', 'USER_NOT_FOUND']);

/** 다른 관리자가 먼저 처리했거나 없는 회원이다. 목록이 예전 것이므로 다시 받아야 한다. */
export function isStaleMember(error: unknown): boolean {
  return STALE_CODES.has(problemCode(error) ?? '');
}

/** 처리하지 못한 이유와 다음에 할 수 있는 일. */
export function actionFailure(error: unknown): ConfirmFailure {
  if (error instanceof NotSentError) return { message: MEMBER_MESSAGES.network, next: 'retry' };
  if (problemCode(error) === 'CANNOT_SUSPEND_SELF') return { message: MEMBER_MESSAGES.self, next: 'none' };
  switch (isApiError(error) ? error.status : undefined) {
    case 0:
      return { message: MEMBER_MESSAGES.network, next: 'retry' };
    case 401:
      return { message: MEMBER_MESSAGES.expired, next: 'login' };
    case 403:
      return { message: MEMBER_MESSAGES.rejected, next: 'none' };
    case 429:
      return { message: MEMBER_MESSAGES.rateLimited, next: 'retry' };
    default:
      return { message: MEMBER_MESSAGES.failed, next: 'retry' };
  }
}
