import { useCallback, useEffect, useRef, useState, type ReactNode } from 'react';
import { usePrefersReducedMotion } from '../../lib/usePrefersReducedMotion';
import styles from './Rail.module.css';
import { useRailEntrance } from './useRailEntrance';

interface RailProps {
  /** 목록 이름(스크린리더). 예: "박스오피스 순위" */
  label: string;
  /** `<li>` 항목들 */
  children: ReactNode;
}

/** 한 번 넘길 때 보이는 폭의 몇 배만큼 움직일지. 1 보다 작게 두어 앞 화면의 끝 항목이 조금 남게 한다. */
const PAGE_RATIO = 0.85;

/**
 * 가로 레일. 네이티브 스크롤과 scroll-snap 이라 터치는 관성 그대로, 키보드는 각 링크에 Tab 하면 브라우저가 보이게 스크롤한다
 * (design-direction 2-8 캐러셀: Swiper 대신 scroll-snap). 넓은 화면의 마우스 사용자에게만 좌우 버튼을 늘 흐리게 보이고,
 * 레일에 마우스를 올리면 또렷하게 한다. 버튼은 키보드·스크린리더에는 숨긴다(링크로 이미 모든 항목에 닿을 수 있다).
 * 양 끝의 흐림은 그 방향으로 더 넘길 수 있을 때만 켠다. 처음 화면에 들어올 때 한 번 포스터가 차례로 등장한다(useRailEntrance).
 */
export function Rail({ label, children }: RailProps) {
  const railRef = useRef<HTMLDivElement>(null);
  const trackRef = useRef<HTMLUListElement>(null);
  const reducedMotion = usePrefersReducedMotion();
  const entrance = useRailEntrance(label, railRef, trackRef, reducedMotion);
  const [atStart, setAtStart] = useState(true);
  const [atEnd, setAtEnd] = useState(true);

  const measure = useCallback(() => {
    const track = trackRef.current;
    if (!track) return;
    const max = track.scrollWidth - track.clientWidth;
    // 상태가 바뀔 때만 다시 그린다(스크롤 중 매 프레임 렌더하지 않게).
    setAtStart(track.scrollLeft <= 1);
    setAtEnd(track.scrollLeft >= max - 1);
  }, []);

  useEffect(() => {
    const track = trackRef.current;
    if (!track) return undefined;
    measure();
    track.addEventListener('scroll', measure, { passive: true });
    const resize = typeof ResizeObserver === 'function' ? new ResizeObserver(measure) : null;
    resize?.observe(track);
    return () => {
      track.removeEventListener('scroll', measure);
      resize?.disconnect();
    };
  }, [measure]);

  function page(direction: 1 | -1) {
    const track = trackRef.current;
    if (!track || typeof track.scrollBy !== 'function') return;
    track.scrollBy({ left: direction * track.clientWidth * PAGE_RATIO, behavior: reducedMotion ? 'auto' : 'smooth' });
  }

  return (
    <div
      ref={railRef}
      className={styles.rail}
      data-at-start={atStart}
      data-at-end={atEnd}
      data-enter={entrance.pending ? 'pending' : undefined}
      onFocus={entrance.onFocus}
    >
      <ul ref={trackRef} className={styles.track} aria-label={label}>
        {children}
      </ul>
      <button
        type="button"
        className={styles.arrow}
        data-direction="prev"
        tabIndex={-1}
        aria-hidden="true"
        disabled={atStart}
        onClick={() => {
          page(-1);
        }}
      >
        <Chevron />
      </button>
      <button
        type="button"
        className={styles.arrow}
        data-direction="next"
        tabIndex={-1}
        aria-hidden="true"
        disabled={atEnd}
        onClick={() => {
          page(1);
        }}
      >
        <Chevron />
      </button>
    </div>
  );
}

function Chevron() {
  return (
    <svg viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" strokeWidth="2" aria-hidden="true" focusable="false">
      <polyline points="9 6 15 12 9 18" />
    </svg>
  );
}
