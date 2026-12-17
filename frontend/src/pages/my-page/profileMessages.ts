import { isApiError, problemCode } from '../../api/http';
import { NotSentError } from '../../auth/confirmSameUser';

export const PROFILE_MESSAGES = {
  /** 서버 렌더링 화면과 같은 문구(/my-page/profile?success). */
  saved: '닉네임이 변경되었습니다.',
  required: '닉네임을 입력해주세요.',
  taken: '이미 사용 중인 닉네임입니다.',
  expired: '로그인이 만료됐어요. 이 화면을 둔 채 새 탭에서 로그인한 뒤 다시 시도해 주세요.',
  rateLimited: '요청이 너무 많아요. 잠시 뒤에 다시 시도해 주세요.',
  rejected: '요청을 확인하지 못했어요. 다시 시도해 보고, 계속되면 페이지를 새로고침해 주세요.',
  network: '네트워크에 연결되어 있는지 확인한 뒤 다시 시도해 주세요.',
  saveFailed: '저장하지 못했어요. 잠시 뒤에 다시 시도해 주세요.',
  checkFailed: '중복을 확인하지 못했어요. 확인하지 않고 저장해도 돼요.',
} as const;

/** 필드에 연결하지 못한 오류의 문구. fallback 은 원인을 나누지 못한 오류(5xx 등)의 문구다. */
export function profileFailureMessage(error: unknown, fallback: string): string {
  if (error instanceof NotSentError) return PROFILE_MESSAGES.network;
  switch (isApiError(error) ? error.status : undefined) {
    case 0:
      return PROFILE_MESSAGES.network;
    case 401:
      return PROFILE_MESSAGES.expired;
    case 403:
      return PROFILE_MESSAGES.rejected;
    case 429:
      return PROFILE_MESSAGES.rateLimited;
    default:
      return fallback;
  }
}

export function isNicknameTaken(error: unknown): boolean {
  return problemCode(error) === 'NICKNAME_TAKEN';
}
