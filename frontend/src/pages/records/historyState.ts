import { myRecordsHref, parseListState, recordsHref } from './listState';

/**
 * 목록과 상세가 주고받는 history state. 새로고침해도 남고 다른 코드가 넣은 값일 수도 있으므로 읽을 때마다 모양을 확인한다.
 */

/** 다음 화면에서 한 번 보일 안내. 삭제 뒤에는 목록에서, 저장 뒤에는 저장한 기록의 상세에서 보인다. */
export const NOTICE_MESSAGES = {
  deleted: '감상평을 삭제했어요',
  alreadyDeleted: '이미 지워진 감상평이에요',
  created: '감상평을 저장했어요',
  updated: '감상평을 수정했어요',
} as const;

export type RecordNotice = keyof typeof NOTICE_MESSAGES;

/** 상세에서 돌아갈 수 있는 목록. state 에는 주소가 아니라 이 이름만 싣는다(임의 주소로 이동할 수 없게). */
type RecordList = 'records' | 'myRecords';

/** 돌아갈 목록과 그 조건. list 가 없으면 감상평 목록(/records)이다. */
interface ReturnState {
  listSearch: string;
  list?: 'myRecords';
}

/** 상세로 갈 때: 보던 목록과 쿼리를 넘겨 "목록으로"와 삭제 뒤 이동이 같은 조건으로 돌아가게 한다. */
export function detailStateFrom(listSearch: string, list: RecordList = 'records'): ReturnState {
  return list === 'myRecords' ? { listSearch, list } : { listSearch };
}

/** 상세에서 돌아갈 목록 주소. 목록에서 오지 않았으면 감상평 목록의 첫 화면이다. */
export function listHrefFrom(state: unknown): string {
  const from = withoutNotice(state);
  if (!from) return '/records';
  const conditions = parseListState(new URLSearchParams(from.listSearch));
  return from.list === 'myRecords' ? myRecordsHref(conditions) : recordsHref(conditions);
}

export function noticeState(notice: RecordNotice) {
  return { recordNotice: notice };
}

/** 저장 뒤 상세로 갈 때: 안내를 싣고, 상세에서 넘겨받은 목록과 조건은 그대로 돌려준다. */
export function savedState(notice: RecordNotice, formState: unknown) {
  return { ...withoutNotice(formState), ...noticeState(notice) };
}

export function noticeFrom(state: unknown): RecordNotice | null {
  const notice = readString(state, 'recordNotice');
  return notice !== null && Object.hasOwn(NOTICE_MESSAGES, notice) ? (notice as RecordNotice) : null;
}

/** 안내를 뺀 state. 안내를 읽은 뒤에도 "목록으로"가 돌아갈 조건은 남긴다. */
export function withoutNotice(state: unknown): ReturnState | null {
  const listSearch = readString(state, 'listSearch');
  if (listSearch === null) return null;
  return detailStateFrom(listSearch, readString(state, 'list') === 'myRecords' ? 'myRecords' : 'records');
}

function readString(state: unknown, key: string): string | null {
  if (typeof state !== 'object' || state === null) return null;
  const value = (state as Record<string, unknown>)[key];
  return typeof value === 'string' ? value : null;
}
