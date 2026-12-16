import { isApiError, problemCode } from '../../../api/http';

/** 저장 요청을 보내기 전에 실패했다. 응답이 없는 오류와 달리 저장되지 않은 것이 확실하다. */
export class NotSentError extends Error {}

export interface SaveFailure {
  /**
   * 다음에 할 수 있는 일.
   * - retry: 그대로 다시 저장한다.
   * - checkFirst: 저장됐을 수 있다. "내 감상평"에서 확인한 뒤 다시 저장한다.
   * - login: 다시 로그인한 뒤 이어 쓴다.
   * - openRecord: 수정할 권한이 없다. 상세를 본다.
   * - writeNew: 기록이 없어졌다. 새로 쓴다.
   */
  next: 'retry' | 'checkFirst' | 'login' | 'openRecord' | 'writeNew';
  message: string;
}

export const SAVE_MESSAGES = {
  expired: '로그인이 만료됐어요. 쓰던 내용은 이 기기에 임시 저장했어요. 다시 로그인하면 이어서 쓸 수 있어요.',
  expiredNotKept:
    '로그인이 만료됐어요. 이 브라우저에는 임시 저장할 수 없으니, 이 화면을 둔 채 새 탭에서 로그인한 뒤 다시 저장해 주세요.',
  unknown: '응답을 받지 못했어요. 이미 저장됐을 수 있으니 내 감상평에서 확인한 뒤 다시 저장해 주세요.',
  network: '네트워크에 연결되어 있는지 확인한 뒤 다시 시도해 주세요.',
  forbidden: '이 감상평을 수정할 권한이 없어요. 작성자나 관리자만 수정할 수 있어요.',
  rejected: '요청을 확인하지 못했어요. 쓰던 내용은 그대로 있어요. 다시 저장해 보고, 계속되면 페이지를 새로고침해 주세요.',
  gone: '지워진 감상평이라 수정할 수 없어요. 필요한 내용은 복사해 새 감상평으로 남겨 주세요.',
  invalid: '저장할 수 없는 값이 있어요. 입력한 내용을 확인한 뒤 다시 저장해 주세요.',
  failed: '저장하지 못했어요. 쓰던 내용은 그대로 있어요. 잠시 뒤에 다시 시도해 주세요.',
} as const;

/**
 * 앱의 응답을 받지 못했는지. 네트워크 오류(0), 앱까지 다녀오지 못했거나 중간에 끊긴 프록시 오류(Problem 본문 없는 5xx),
 * 읽지 못한 성공 응답이다. 작성은 되풀이하면 기록이 두 개 생기므로 저장됐을 수도 있다고 본다.
 */
function isOutcomeUnknown(error: unknown): boolean {
  if (!isApiError(error) || error.problem) return false;
  return error.status === 0 || error.status >= 500 || (error.status >= 200 && error.status < 300);
}

/** 필드에 연결하지 못한 저장 실패. 수정은 되풀이해도 결과가 같으므로 응답이 없어도 다시 시도하게 한다. */
export function saveFailureFrom(error: unknown, isNew: boolean): SaveFailure {
  if (error instanceof NotSentError) return { next: 'retry', message: SAVE_MESSAGES.network };
  if (isNew && isOutcomeUnknown(error)) return { next: 'checkFirst', message: SAVE_MESSAGES.unknown };
  switch (problemCode(error)) {
    case 'RECORD_FORBIDDEN':
      return { next: 'openRecord', message: SAVE_MESSAGES.forbidden };
    case 'RECORD_NOT_FOUND':
      return { next: 'writeNew', message: SAVE_MESSAGES.gone };
  }
  switch (isApiError(error) ? error.status : undefined) {
    case 401:
      return { next: 'login', message: SAVE_MESSAGES.expired };
    case 403:
      return { next: 'retry', message: SAVE_MESSAGES.rejected };
    case 400:
      return { next: 'retry', message: SAVE_MESSAGES.invalid };
    case 0:
      return { next: 'retry', message: SAVE_MESSAGES.network };
    default:
      return { next: 'retry', message: SAVE_MESSAGES.failed };
  }
}
