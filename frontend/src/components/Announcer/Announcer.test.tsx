import { act, render, screen } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { Announcer } from './Announcer';

describe('Announcer', () => {
  beforeEach(() => {
    vi.useFakeTimers();
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  function advance(ms: number) {
    act(() => {
      vi.advanceTimersByTime(ms);
    });
  }

  it('처음 그릴 때는 비어 있고 다음 틱에 문장을 넣는다', () => {
    render(<Announcer urgency="assertive" message="실패했어요" />);
    const region = screen.getByRole('alert');

    expect(region.textContent).toBe('');
    advance(50);
    expect(region.textContent).toBe('실패했어요');
  });

  it('제출하며 비웠다가 지연보다 빨리 같은 문장을 다시 받아도 영역을 비웠다가 다시 넣는다', () => {
    const { rerender } = render(<Announcer urgency="assertive" message="실패했어요" />);
    const region = screen.getByRole('alert');
    advance(50);
    expect(region.textContent).toBe('실패했어요');

    rerender(<Announcer urgency="assertive" message={null} />);
    advance(10);
    rerender(<Announcer urgency="assertive" message="실패했어요" />);

    // 같은 문장이어도 내용이 한 번 비워져야 스크린리더가 바뀐 것으로 보고 다시 읽는다.
    advance(0);
    expect(region.textContent).toBe('');
    advance(50);
    expect(region.textContent).toBe('실패했어요');
  });

  it('message 가 null 이면 비운다', () => {
    const { rerender } = render(<Announcer message="안내" />);
    const region = screen.getByRole('status');
    advance(50);
    rerender(<Announcer message={null} />);
    advance(50);

    expect(region.textContent).toBe('');
  });
});
