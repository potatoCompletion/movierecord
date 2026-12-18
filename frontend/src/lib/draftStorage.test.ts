import { describe, expect, it, vi } from 'vitest';
import {
  clearAllDrafts,
  DRAFT_KEY_PREFIX,
  DRAFT_TTL_DAYS,
  DRAFTS_CLEARED_AT_KEY,
  purgeExpiredDrafts,
  readDraft,
  removeDraft,
  writeDraft,
} from './draftStorage';

const DAY = 24 * 60 * 60 * 1000;
const NEW = { userId: 1, recordId: null };
const EDIT = { userId: 1, recordId: 7 };

describe('draftStorage', () => {
  it('사용자와 화면별로 따로 둔다', () => {
    writeDraft(NEW, 'a', Date.now());
    writeDraft(EDIT, 'b', Date.now());
    expect(readDraft(NEW)?.values).toBe('a');
    expect(readDraft(EDIT)?.values).toBe('b');
    expect(readDraft({ userId: 2, recordId: null })).toBeNull();
    removeDraft(NEW);
    expect(readDraft(NEW)).toBeNull();
    expect(readDraft(EDIT)?.values).toBe('b');
  });

  it(`${String(DRAFT_TTL_DAYS)}일이 지나면 읽지 않고 지운다. 시계가 크게 되돌아가도 남지 않는다`, () => {
    const now = vi.spyOn(Date, 'now');
    for (const shift of [DRAFT_TTL_DAYS * DAY + 1, -(DRAFT_TTL_DAYS * DAY + 1)]) {
      now.mockReturnValue(1_800_000_000_000);
      writeDraft(NEW, 'a', Date.now());
      now.mockReturnValue(1_800_000_000_000 + shift);
      expect(readDraft(NEW)).toBeNull();
      expect(localStorage.length).toBe(0);
    }
  });

  it.each(['{', 'null', '[]', '{"version":0,"savedAt":1,"values":{}}', '{"version":1,"values":{}}'])(
    '읽을 수 없거나 다른 버전이면 버린다: %s',
    (raw) => {
      localStorage.setItem(`${DRAFT_KEY_PREFIX}1:new`, raw);
      expect(readDraft(NEW)).toBeNull();
      expect(localStorage.length).toBe(0);
    },
  );

  it('앱을 열 때 기한이 지난 것과 깨진 것만 지우고 다른 값은 건드리지 않는다', () => {
    localStorage.setItem('other', '{');
    localStorage.setItem(`${DRAFT_KEY_PREFIX}2:new`, '{');
    localStorage.setItem(`${DRAFT_KEY_PREFIX}3:new`, JSON.stringify({ version: 1, savedAt: Date.now() - 8 * DAY, values: {} }));
    writeDraft(NEW, 'a', Date.now());
    purgeExpiredDrafts();
    expect(Object.keys(localStorage).sort()).toEqual([`${DRAFT_KEY_PREFIX}1:new`, 'other'].sort());
  });

  it('로그아웃하면 모두 지우고, 그 전에 열어 둔 화면은 다시 쓰지 못한다', () => {
    const openedAt = Date.now() - 1000;
    writeDraft(NEW, 'a', openedAt);
    writeDraft({ userId: 2, recordId: 5 }, 'b', openedAt);
    clearAllDrafts();
    expect(Object.keys(localStorage)).toEqual([DRAFTS_CLEARED_AT_KEY]);
    expect(writeDraft(NEW, 'a', openedAt)).toBe(false);
    expect(readDraft(NEW)).toBeNull();
    expect(writeDraft(NEW, 'c', Date.now() + 1)).toBe(true);
  });

  it('저장소를 쓸 수 없으면 던지지 않고 실패로 알린다', () => {
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new DOMException('full', 'QuotaExceededError');
    });
    expect(writeDraft(NEW, 'a', Date.now())).toBe(false);
    vi.spyOn(window, 'localStorage', 'get').mockImplementation(() => {
      throw new DOMException('blocked', 'SecurityError');
    });
    expect(readDraft(NEW)).toBeNull();
    expect(() => {
      removeDraft(NEW);
      clearAllDrafts();
      purgeExpiredDrafts();
    }).not.toThrow();
  });

  // 키 이름은 배포된 브라우저의 localStorage 에 이미 남아 있다. 바꾸면 예전 임시 저장을 읽지도 지우지도 못한다.
  it('키 이름은 그대로 둔다', () => {
    expect(DRAFT_KEY_PREFIX).toBe('movierecord:record-draft:');
    expect(DRAFTS_CLEARED_AT_KEY).toBe('movierecord:record-drafts-cleared-at');
  });

  it('로그아웃 정리는 접두사가 같은 키만 지우고 정리 시각을 남긴다', () => {
    localStorage.setItem('other', 'x');
    localStorage.setItem('movierecord:record-draft:9:new', '{');
    clearAllDrafts();
    expect(Object.keys(localStorage).sort()).toEqual(['movierecord:record-drafts-cleared-at', 'other'].sort());
  });
});
