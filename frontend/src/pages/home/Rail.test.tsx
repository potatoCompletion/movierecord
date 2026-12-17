import { act, fireEvent, render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { Rail } from './Rail';
import railCss from './Rail.module.css?raw';

/** jsdom 은 레이아웃이 없어 스크롤 크기를 직접 정한다. */
function layout(track: HTMLElement, { scrollWidth, clientWidth, scrollLeft }: Record<string, number>) {
  Object.defineProperty(track, 'scrollWidth', { configurable: true, value: scrollWidth });
  Object.defineProperty(track, 'clientWidth', { configurable: true, value: clientWidth });
  Object.defineProperty(track, 'scrollLeft', { configurable: true, writable: true, value: scrollLeft });
}

function renderRail() {
  const view = render(
    <Rail label="테스트 목록">
      {Array.from({ length: 8 }, (_, index) => (
        <li key={index}>
          <a href={`/movie/${String(index + 1)}`}>{`영화 ${String(index + 1)}`}</a>
        </li>
      ))}
    </Rail>,
  );
  const track = screen.getByRole('list', { name: '테스트 목록' });
  const rail = track.parentElement as HTMLElement;
  const [prev, next] = Array.from(rail.querySelectorAll('button'));
  return { ...view, track, rail, prev: prev as HTMLButtonElement, next: next as HTMLButtonElement };
}

describe('Rail', () => {
  it('넘길 수 있는 쪽만 표시하고(data-at-start/end), 끝에서는 그 방향 버튼을 끈다', () => {
    const { track, rail, prev, next } = renderRail();

    layout(track, { scrollWidth: 1200, clientWidth: 400, scrollLeft: 0 });
    fireEvent.scroll(track);
    expect(rail.dataset.atStart).toBe('true');
    expect(rail.dataset.atEnd).toBe('false');
    expect(prev.disabled).toBe(true);
    expect(next.disabled).toBe(false);

    layout(track, { scrollWidth: 1200, clientWidth: 400, scrollLeft: 400 });
    fireEvent.scroll(track);
    expect(rail.dataset.atStart).toBe('false');
    expect(rail.dataset.atEnd).toBe('false');

    layout(track, { scrollWidth: 1200, clientWidth: 400, scrollLeft: 800 });
    fireEvent.scroll(track);
    expect(rail.dataset.atEnd).toBe('true');
    expect(next.disabled).toBe(true);
  });

  it('화살표는 보이는 폭의 85% 만큼 넘기고, 키보드·스크린리더에는 숨긴다', () => {
    const { track, prev, next } = renderRail();
    const scrollBy = vi.fn();
    Object.defineProperty(track, 'scrollBy', { configurable: true, value: scrollBy });
    layout(track, { scrollWidth: 1200, clientWidth: 400, scrollLeft: 400 });
    act(() => {
      fireEvent.scroll(track);
    });

    fireEvent.click(next);
    fireEvent.click(prev);

    expect(scrollBy).toHaveBeenNthCalledWith(1, { left: 340, behavior: 'smooth' });
    expect(scrollBy).toHaveBeenNthCalledWith(2, { left: -340, behavior: 'smooth' });
    expect(next.tabIndex).toBe(-1);
    expect(next.getAttribute('aria-hidden')).toBe('true');
    // 목록의 링크는 그대로 Tab 으로 닿는다.
    expect(screen.getAllByRole('link')).toHaveLength(8);
  });

  // jsdom 은 레이아웃이 없어 CSS 를 읽어 확인한다. static 이면 링크 없는 항목의 숨김 글(visually-hidden, absolute)이 잘리지 않고 문서 폭을 넓힌다.
  it('스크롤 컨테이너(.track)가 절대 배치 자손의 컨테이닝 블록이다', () => {
    const track = /^ {2}\.track \{([^}]*)\}/m.exec(railCss)?.[1];
    expect(track).toMatch(/overflow-x:\s*auto;/);
    expect(track).toMatch(/position:\s*relative;/);
  });
});
