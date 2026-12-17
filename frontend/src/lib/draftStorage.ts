/**
 * 감상평 임시 저장이 쓰는 localStorage 칸. 사용자 id 와 화면(작성 / 수정할 기록 id)별로 하나씩 둔다.
 * 읽은 값의 모양은 호출하는 쪽이 검사한다(pages/records/form/draftValues.ts).
 *
 * 서버 렌더링 화면(/admin/members 등)의 로그아웃도 임시 저장을 지운다. 아래 두 키 이름을 바꾸면 backend 의 static/js/logout.js 도 함께 바꾼다.
 */
export const DRAFT_KEY_PREFIX = 'movierecord:record-draft:';
/** 마지막으로 로그아웃하며 모두 지운 시각. 그 전에 열어 둔 화면(다른 탭 포함)은 이 뒤로 임시 저장을 쓰지 않는다. */
export const DRAFTS_CLEARED_AT_KEY = 'movierecord:record-drafts-cleared-at';

/** 저장 형식의 버전. 값의 모양을 바꾸면 올린다. 다른 버전의 임시 저장은 읽지 않고 버린다. */
const DRAFT_VERSION = 1;
export const DRAFT_TTL_DAYS = 7;
const DRAFT_TTL_MS = DRAFT_TTL_DAYS * 24 * 60 * 60 * 1000;

export interface DraftSlot {
  userId: number;
  /** 수정할 기록. 새로 쓰는 화면은 null. */
  recordId: number | null;
}

export interface StoredDraft {
  savedAt: number;
  values: unknown;
}

function keyOf({ userId, recordId }: DraftSlot): string {
  return `${DRAFT_KEY_PREFIX}${String(userId)}:${recordId === null ? 'new' : String(recordId)}`;
}

/** 저장소를 쓸 수 없으면(차단, 용량 초과) fallback 을 돌려준다. 임시 저장이 없어도 폼은 동작해야 한다. */
function withStorage<T>(fallback: T, task: (storage: Storage) => T): T {
  try {
    return task(window.localStorage);
  } catch {
    return fallback;
  }
}

/** 형식과 버전이 맞고 기한이 지나지 않은 것만 돌려준다. 기기 시계가 크게 바뀌어 앞선 시각이 된 것도 기한이 지난 것으로 본다. */
function parse(raw: string, now: number): StoredDraft | null {
  let body: unknown;
  try {
    body = JSON.parse(raw);
  } catch {
    return null;
  }
  if (typeof body !== 'object' || body === null) return null;
  const { version, savedAt, values } = body as Record<string, unknown>;
  if (version !== DRAFT_VERSION || typeof savedAt !== 'number') return null;
  return Math.abs(now - savedAt) <= DRAFT_TTL_MS ? { savedAt, values } : null;
}

function draftKeys(storage: Storage): string[] {
  return Array.from({ length: storage.length }, (_, index) => storage.key(index)).filter(
    (key): key is string => key?.startsWith(DRAFT_KEY_PREFIX) ?? false,
  );
}

/** 읽을 수 없는 임시 저장은 지우고 null 을 돌려준다. */
export function readDraft(slot: DraftSlot): StoredDraft | null {
  return withStorage(null, (storage) => {
    const raw = storage.getItem(keyOf(slot));
    if (raw === null) return null;
    const draft = parse(raw, Date.now());
    if (!draft) storage.removeItem(keyOf(slot));
    return draft;
  });
}

/** 저장했으면 true. openedAt(폼을 연 시각) 뒤에 로그아웃했으면 쓰지 않는다. */
export function writeDraft(slot: DraftSlot, values: unknown, openedAt: number): boolean {
  return withStorage(false, (storage) => {
    if (Number(storage.getItem(DRAFTS_CLEARED_AT_KEY) ?? 0) >= openedAt) return false;
    storage.setItem(keyOf(slot), JSON.stringify({ version: DRAFT_VERSION, savedAt: Date.now(), values }));
    return true;
  });
}

export function removeDraft(slot: DraftSlot): void {
  withStorage(undefined, (storage) => {
    storage.removeItem(keyOf(slot));
  });
}

/** 로그아웃: 이 브라우저의 임시 저장을 사용자와 관계없이 모두 지운다. */
export function clearAllDrafts(): void {
  withStorage(undefined, (storage) => {
    for (const key of draftKeys(storage)) storage.removeItem(key);
    storage.setItem(DRAFTS_CLEARED_AT_KEY, String(Date.now()));
  });
}

/** 앱을 열 때: 기한이 지났거나 읽을 수 없는 임시 저장을 지운다(작성 화면을 다시 열지 않아도 남지 않게). */
export function purgeExpiredDrafts(): void {
  withStorage(undefined, (storage) => {
    const now = Date.now();
    for (const key of draftKeys(storage)) {
      if (!parse(storage.getItem(key) ?? '', now)) storage.removeItem(key);
    }
  });
}
