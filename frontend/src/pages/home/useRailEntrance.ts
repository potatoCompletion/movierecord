import { useCallback, useEffect, useState, type RefObject } from 'react';

/** 이번 방문(SPA 세션)에 등장을 이미 재생한 레일. 상세에 갔다 SPA 안에서 돌아와도 다시 재생하지 않는다. */
const playedRails = new Set<string>();

/** 레일이 이만큼 보이면 등장을 시작한다. */
const VISIBLE_RATIO = 0.25;
/** 화면이 아주 넓어도 전체 시간이 늘어나지 않게, 이 순서 뒤의 포스터는 같은 때 시작한다. */
const MAX_STAGGER_STEPS = 8;

/**
 * 거리·간격·길이·가속은 Rail.module.css 의 `--rail-enter-*` 에서 읽는다(길이·가속은 모션 토큰).
 * 아래 값은 CSS 를 읽지 못할 때만 쓴다.
 */
const FALLBACK = { distance: '24px', step: 60, duration: 420, easing: 'cubic-bezier(0.22, 1, 0.36, 1)' };

function canAnimate(): boolean {
  return typeof IntersectionObserver === 'function' && typeof Element.prototype.animate === 'function';
}

/** "420ms"·"0.42s" 를 밀리초로. 읽지 못하면 null. */
function toMs(value: string): number | null {
  const match = /^([\d.]+)(ms|s)$/.exec(value.trim());
  if (!match) return null;
  const amount = Number(match[1]);
  return match[2] === 's' ? amount * 1000 : amount;
}

function readTiming(rail: HTMLElement) {
  const style = getComputedStyle(rail);
  const read = (name: string) => style.getPropertyValue(name).trim();
  return {
    distance: read('--rail-enter-distance') || FALLBACK.distance,
    step: toMs(read('--rail-enter-step')) ?? FALLBACK.step,
    duration: toMs(read('--rail-enter-duration')) ?? FALLBACK.duration,
    easing: read('--rail-enter-easing') || FALLBACK.easing,
  };
}

/** 지금 레일 안에서 보이는 포스터만 왼쪽부터 차례로 옆에서 밀려 들어오게 한다. 나머지는 그대로 보인다. */
function playEntrance(rail: HTMLElement, track: HTMLElement) {
  const { distance, step, duration, easing } = readTiming(rail);
  const bounds = track.getBoundingClientRect();
  const visible = Array.from(track.children).filter((item) => {
    const box = item.getBoundingClientRect();
    return box.right > bounds.left && box.left < bounds.right;
  });
  visible.forEach((item, order) => {
    // transform·opacity 만 움직인다. backwards: 지연 동안 첫 모습을 유지하고 끝나면 원래 스타일로.
    // <li> 가 아니라 그 안을 움직인다. <li> 는 scroll-snap 기준이라, 옮기면 브라우저가 따라 스크롤해 목록 위치가 바뀐다.
    for (const content of Array.from(item.children)) {
      content.animate(
        [
          { opacity: 0, transform: `translateX(${distance})` },
          { opacity: 1, transform: 'none' },
        ],
        { duration, easing, delay: Math.min(order, MAX_STAGGER_STEPS) * step, fill: 'backwards' },
      );
    }
  });
}

/**
 * 레일이 처음 화면에 들어올 때 포스터 등장(design-direction 2-8 캐러셀). 레일마다(`key`) 한 번만 재생한다.
 * 재생할 수 있는 환경(IntersectionObserver·Web Animations 지원, 움직임 줄이기 꺼짐)에서만 기다리는 동안 포스터를 감춘다.
 * 그 밖에는 처음부터 그대로 보인다. 기다리는 동안 키보드로 들어오면 바로 보인다.
 *
 * @returns pending: 화면에 들어오기를 기다리는 중(CSS 가 포스터를 감춘다). onFocus: 레일 바깥 틀(목록을 감싼 요소)에 단다.
 */
export function useRailEntrance(
  key: string,
  railRef: RefObject<HTMLElement | null>,
  trackRef: RefObject<HTMLElement | null>,
  reducedMotion: boolean,
): { pending: boolean; onFocus: () => void } {
  const [waiting, setWaiting] = useState(() => !reducedMotion && !playedRails.has(key) && canAnimate());
  // 기다리는 중에 움직임 줄이기를 켜면 바로 보인다.
  const pending = waiting && !reducedMotion;

  const markPlayed = useCallback(() => {
    playedRails.add(key);
    setWaiting(false);
  }, [key]);

  useEffect(() => {
    const rail = railRef.current;
    const track = trackRef.current;
    if (!pending || !rail || !track) return undefined;
    const observer = new IntersectionObserver(
      (entries) => {
        if (!entries.some((entry) => entry.isIntersecting)) return;
        observer.disconnect();
        playEntrance(rail, track);
        markPlayed();
      },
      { threshold: VISIBLE_RATIO },
    );
    observer.observe(rail);
    return () => {
      observer.disconnect();
    };
  }, [pending, railRef, trackRef, markPlayed]);

  return { pending, onFocus: pending ? markPlayed : noop };
}

function noop() {
  /* 이미 보인다 */
}
