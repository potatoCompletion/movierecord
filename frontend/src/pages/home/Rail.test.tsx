import { act, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { Rail } from './Rail';
import railCss from './Rail.module.css?raw';

/** jsdom 은 레이아웃이 없어 스크롤 크기를 직접 정한다. */
function layout(track: HTMLElement, { scrollWidth, clientWidth, scrollLeft }: Record<string, number>) {
  Object.defineProperty(track, 'scrollWidth', { configurable: true, value: scrollWidth });
  Object.defineProperty(track, 'clientWidth', { configurable: true, value: clientWidth });
  Object.defineProperty(track, 'scrollLeft', { configurable: true, writable: true, value: scrollLeft });
}

function renderRail(label = '테스트 목록') {
  const view = render(
    <Rail label={label}>
      {Array.from({ length: 8 }, (_, index) => (
        <li key={index}>
          <a href={`/movie/${String(index + 1)}`}>{`영화 ${String(index + 1)}`}</a>
        </li>
      ))}
    </Rail>,
  );
  const track = screen.getByRole('list', { name: label });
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

/** 레일이 화면에 들어왔는지 테스트에서 직접 알린다. */
class FakeIntersectionObserver {
  static instances: FakeIntersectionObserver[] = [];
  readonly observed: Element[] = [];
  disconnected = false;
  constructor(
    private readonly callback: IntersectionObserverCallback,
    readonly options?: IntersectionObserverInit,
  ) {
    FakeIntersectionObserver.instances.push(this);
  }
  observe(target: Element) {
    this.observed.push(target);
  }
  unobserve() {
    /* 쓰지 않음 */
  }
  disconnect() {
    this.disconnected = true;
  }
  takeRecords(): IntersectionObserverEntry[] {
    return [];
  }
  /** 연결이 끊긴 뒤에는 브라우저처럼 알리지 않는다. */
  show(isIntersecting = true) {
    if (this.disconnected) return;
    const entries = this.observed.map(
      (target) => ({ target, isIntersecting, intersectionRatio: isIntersecting ? 1 : 0 }) as unknown as IntersectionObserverEntry,
    );
    this.callback(entries, this as unknown as IntersectionObserver);
  }
}

function stubReducedMotion(reduce: boolean) {
  vi.stubGlobal(
    'matchMedia',
    vi.fn((query: string) => ({
      matches: reduce && query.includes('prefers-reduced-motion: reduce'),
      media: query,
      addEventListener: vi.fn(),
      removeEventListener: vi.fn(),
    })),
  );
}

/** Web Animations(jsdom 에 없음)와 IntersectionObserver 를 갖춘 브라우저를 흉내 낸다. */
function stubAnimationSupport() {
  FakeIntersectionObserver.instances = [];
  vi.stubGlobal('IntersectionObserver', FakeIntersectionObserver);
  const animate = vi.fn();
  Object.defineProperty(Element.prototype, 'animate', { configurable: true, writable: true, value: animate });
  return animate;
}

/** 레일 폭 400px, 포스터는 150px 간격. 처음 보이는 것은 앞의 세 장(0, 150, 300)뿐이다. */
function layoutPosters(track: HTMLElement) {
  const rect = (left: number, width: number) => ({ left, right: left + width, top: 0, bottom: 300, width, height: 300, x: left, y: 0 }) as DOMRect;
  track.getBoundingClientRect = () => rect(0, 400);
  Array.from(track.children).forEach((item, index) => {
    (item as HTMLElement).getBoundingClientRect = () => rect(index * 150, 140);
  });
}

describe('Rail 등장', () => {
  afterEach(() => {
    Reflect.deleteProperty(Element.prototype, 'animate');
  });

  it('처음 화면에 들어올 때 보이는 포스터만 왼쪽부터 차례로 한 번 등장하고, 다시 보여도 반복하지 않는다', () => {
    const animate = stubAnimationSupport();
    const { rail, track } = renderRail('등장 목록 1');
    layoutPosters(track);
    const [observer] = FakeIntersectionObserver.instances;

    // 화면에 들어오기 전에는 기다린다(포스터는 CSS 로 감춰 둔다).
    expect(rail.dataset.enter).toBe('pending');
    expect(observer?.observed).toEqual([rail]);
    act(() => {
      observer?.show(false);
    });
    expect(animate).not.toHaveBeenCalled();
    expect(rail.dataset.enter).toBe('pending');

    act(() => {
      observer?.show();
    });

    // 보이는 세 장만, 왼쪽부터 간격을 두고. 이동은 transform·opacity 만 쓴다.
    expect(animate).toHaveBeenCalledTimes(3);
    const calls = animate.mock.calls as [Keyframe[], KeyframeAnimationOptions][];
    const targets = animate.mock.contexts as Element[];
    // <li>(scroll-snap 기준)가 아니라 그 안의 내용을 움직인다. <li> 를 옮기면 브라우저가 따라 스크롤한다.
    expect(targets).toEqual(Array.from(track.children).slice(0, 3).map((item) => item.firstElementChild));
    const delays = calls.map(([, options]) => options.delay ?? 0);
    expect(delays[0]).toBe(0);
    expect(delays[1]).toBeGreaterThan(0);
    expect(delays[2]).toBeGreaterThan(delays[1] ?? 0);
    for (const [keyframes, options] of calls) {
      expect(keyframes).toHaveLength(2);
      for (const frame of keyframes) {
        expect(Object.keys(frame).filter((key) => key !== 'offset').sort()).toEqual(['opacity', 'transform']);
      }
      expect(keyframes[0]?.opacity).toBe(0);
      expect(keyframes[1]).toMatchObject({ opacity: 1, transform: 'none' });
      // 지연 동안 첫 모습(투명)을 유지하고, 끝나면 원래 스타일로 돌아간다.
      expect(options.fill).toBe('backwards');
    }
    expect(rail.dataset.enter).toBeUndefined();
    expect(observer?.disconnected).toBe(true);

    // 위아래로 다시 스크롤해 보여도 반복하지 않는다.
    act(() => {
      observer?.show();
    });
    expect(animate).toHaveBeenCalledTimes(3);
  });

  it('SPA 안에서 홈으로 돌아와 레일을 다시 그려도 등장을 반복하지 않는다', () => {
    const animate = stubAnimationSupport();
    const first = renderRail('등장 목록 2');
    layoutPosters(first.track);
    act(() => {
      FakeIntersectionObserver.instances[0]?.show();
    });
    expect(animate).toHaveBeenCalledTimes(3);
    first.unmount();

    const again = renderRail('등장 목록 2');
    expect(again.rail.dataset.enter).toBeUndefined();
    expect(FakeIntersectionObserver.instances).toHaveLength(1);
    expect(animate).toHaveBeenCalledTimes(3);
  });

  it('한 번도 보이지 않은 채 떠났다면 돌아와서 처음 보일 때 등장한다', () => {
    const animate = stubAnimationSupport();
    renderRail('등장 목록 3').unmount();
    expect(FakeIntersectionObserver.instances[0]?.disconnected).toBe(true);

    const again = renderRail('등장 목록 3');
    layoutPosters(again.track);
    expect(again.rail.dataset.enter).toBe('pending');
    act(() => {
      FakeIntersectionObserver.instances[1]?.show();
    });
    expect(animate).toHaveBeenCalledTimes(3);
  });

  it('IntersectionObserver 가 없으면 애니메이션 없이 포스터를 모두 보인다', () => {
    expect(typeof globalThis.IntersectionObserver).toBe('undefined');
    const animate = vi.fn();
    Object.defineProperty(Element.prototype, 'animate', { configurable: true, writable: true, value: animate });
    const { rail } = renderRail('등장 목록 4');

    expect(rail.dataset.enter).toBeUndefined();
    expect(animate).not.toHaveBeenCalled();
    expect(screen.getAllByRole('link')).toHaveLength(8);
  });

  it('Web Animations 가 없으면 애니메이션 없이 포스터를 모두 보인다', () => {
    FakeIntersectionObserver.instances = [];
    vi.stubGlobal('IntersectionObserver', FakeIntersectionObserver);
    const { rail } = renderRail('등장 목록 5');

    expect(rail.dataset.enter).toBeUndefined();
    expect(FakeIntersectionObserver.instances).toHaveLength(0);
  });

  it('움직임 줄이기를 켜면 기다리거나 움직이지 않고 바로 보인다', () => {
    stubReducedMotion(true);
    const animate = stubAnimationSupport();
    const { rail } = renderRail('등장 목록 6');

    expect(rail.dataset.enter).toBeUndefined();
    expect(FakeIntersectionObserver.instances).toHaveLength(0);
    expect(animate).not.toHaveBeenCalled();
  });

  it('기다리는 동안 키보드로 들어오면 애니메이션 없이 바로 보인다', () => {
    const animate = stubAnimationSupport();
    const { rail } = renderRail('등장 목록 7');
    expect(rail.dataset.enter).toBe('pending');

    act(() => {
      screen.getAllByRole('link')[0]?.focus();
    });

    expect(rail.dataset.enter).toBeUndefined();
    expect(FakeIntersectionObserver.instances[0]?.disconnected).toBe(true);
    expect(animate).not.toHaveBeenCalled();
  });

  // jsdom 은 CSS 를 적용하지 않아 규칙을 읽어 확인한다.
  it('기다리는 동안의 감춤은 움직임 줄이기가 꺼진 환경에서만 적용된다', () => {
    const hidden = /\[data-enter='pending'\][^{]*\{[^}]*opacity:\s*0/.exec(railCss);
    expect(hidden).not.toBeNull();
    const before = railCss.slice(0, hidden?.index);
    expect(before.lastIndexOf('@media (prefers-reduced-motion: no-preference)')).toBeGreaterThan(before.lastIndexOf('}\n  }'));
  });
});

describe('Rail 화살표 CSS', () => {
  const pointerBlock = /@media \(hover: hover\) and \(pointer: fine\) and \(min-width: 600px\) \{([\s\S]*?)\n {2}\}/.exec(railCss)?.[1] ?? '';

  it('마우스를 쓰는 넓은 화면에서는 올리지 않아도 흐리게 보이고, 올리면 또렷해진다', () => {
    const rest = /^ {4}\.arrow \{([^}]*)\}/m.exec(pointerBlock)?.[1] ?? '';
    const opacity = /opacity:\s*([\d.]+)/.exec(rest)?.[1];
    expect(Number(opacity)).toBeGreaterThan(0);
    expect(Number(opacity)).toBeLessThan(1);
    expect(pointerBlock).toMatch(/\.rail:hover \.arrow:not\(:disabled\)[^{]*\{[^}]*opacity:\s*1;/);
  });

  it('더 넘길 수 없는 쪽 화살표는 숨기고, 터치·좁은 화면에서는 그리지 않는다', () => {
    expect(pointerBlock).toMatch(/\.arrow:disabled \{[^}]*visibility:\s*hidden;/);
    expect(railCss).toMatch(/^ {2}\.arrow \{\s*display:\s*none;\s*\}/m);
  });
});
