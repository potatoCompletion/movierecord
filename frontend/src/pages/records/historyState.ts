import { parseListState, recordsHref } from './listState';

/**
 * 목록과 상세가 주고받는 history state. 새로고침해도 남고 다른 코드가 넣은 값일 수도 있으므로 읽을 때마다 모양을 확인한다.
 */

/** 삭제 뒤 목록에서 한 번 보일 안내. */
export type RecordNotice = 'deleted' | 'alreadyDeleted';

/** 상세로 갈 때: 보던 목록의 쿼리를 넘겨 "목록으로"와 삭제 뒤 이동이 같은 조건으로 돌아가게 한다. */
export function detailStateFrom(listSearch: string) {
  return { listSearch };
}

/** 상세에서 돌아갈 목록 주소. 목록에서 오지 않았으면 첫 화면이다. */
export function listHrefFrom(state: unknown): string {
  const search = readString(state, 'listSearch');
  return search === null ? '/records' : recordsHref(parseListState(new URLSearchParams(search)));
}

export function noticeState(notice: RecordNotice) {
  return { recordNotice: notice };
}

export function noticeFrom(state: unknown): RecordNotice | null {
  const notice = readString(state, 'recordNotice');
  return notice === 'deleted' || notice === 'alreadyDeleted' ? notice : null;
}

function readString(state: unknown, key: string): string | null {
  if (typeof state !== 'object' || state === null) return null;
  const value = (state as Record<string, unknown>)[key];
  return typeof value === 'string' ? value : null;
}
