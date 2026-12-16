import { afterEach, describe, expect, it } from 'vitest';
import { ensureHistoryKey } from './router';

describe('ensureHistoryKey', () => {
  afterEach(() => {
    window.history.replaceState(null, '');
  });

  it('키가 없는 항목에만 고유한 키를 준다(새로고침한 항목의 키와 상태는 그대로 둔다)', () => {
    window.history.replaceState(null, '');
    ensureHistoryKey();
    const first = window.history.state as { key: string };
    expect(first.key).toMatch(/^[a-z0-9]+$/);

    ensureHistoryKey();
    expect(window.history.state).toEqual(first);
  });
});
